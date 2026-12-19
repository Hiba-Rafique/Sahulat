import asyncio
import base64
import json
import time
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient

from main import create_app
from providers import Provider, Router
from schemas import AssistRequest, Decision, grounded, stated_budget, validate_decision
from urdu_voice import MODELS, UrduVoice, configured_voice

TOKEN = "test-only-authentication-token"
HEADERS = {"Authorization": f"Bearer {TOKEN}"}
GEMINI = Provider("gemini", "mock-gemini", ("flash", "flash-next", "flash-lite"))
GROQ = Provider("groq", "mock-groq", ("openai/gpt-oss-120b", "openai/gpt-oss-20b"))


def question():
    return {
        "request_id": "00000000-0000-0000-0000-000000000001",
        "session_id": "00000000-0000-0000-0000-000000000002",
        "screen_version": 1,
        "query": "I have 400 rupees and need an AC car",
        "language": "en-US",
        "context": {
            "screen": "FARE_SELECTION", "phase": "COMPARE_RIDES", "goal": "BOOK", "mode": "TEACH",
            "focused": None, "controls": ["CURRENT_FARE"], "rides": [], "current_fare": None,
            "payment": None, "auto_accept": None,
        },
        "memory": {
            "budget_pkr": None, "vehicle": "ANY", "ac_required": False, "recent_rides": [],
            "recent_control": None, "clarification": "NONE",
        },
    }


def decision(**updates):
    return dict(intent="RECOMMEND", goal="BOOK", budget_pkr=400, clear_budget=False, vehicle="CAR",
                ac_required=True, target=None, rides=[], cheaper_alternative=False, clarification="NONE") | updates


def success(request, **updates):
    payload = json.dumps(decision(**updates))
    if "generativelanguage" in request.url.host:
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": payload}]}}]})
    return httpx.Response(200, json={"choices": [{"message": {"content": payload}}]})


def contextual_question():
    data = question()
    data["memory"].update(budget_pkr=600, journey={
        "active": True, "destination": "UNIVERSITY", "destination_confirmed": False,
        "destination_observed": True, "budget_flexible": True, "preferences": ["COOL"],
        "recommendation": None, "ride_choice": None, "pending": "RIDE",
        "history": [{"kind": "PREFERENCE", "intent": "PREFERENCES", "screen": "HOME", "rides": [], "control": None}],
    })
    return data


class RouterTests(unittest.IsolatedAsyncioTestCase):
    async def test_conversation_on_home_without_a_trip_or_action(self):
        data = contextual_question()
        data.update(query="I have never used something like this. Can you help me get comfortable?",
                    language="en-US")
        data["context"].update(screen="HOME", phase="SET_ROUTE", controls=[])
        data["memory"]["turns"] = [
            {"question": "I get anxious when I have to learn apps.",
             "answer": "We can go through it together at your pace."},
            {"question": "My phone number is 03001234567.", "answer": "Thanks for telling me."},
        ]

        def send(request):
            payload = json.loads(request.content)
            prompt = json.loads(payload["messages"][1]["content"])
            self.assertEqual(len(prompt["memory"]["turns"]), 1)
            self.assertNotIn("03001234567", payload["messages"][1]["content"])
            schema = payload["response_format"]["json_schema"]["schema"]
            self.assertIn({"type": "null"}, schema["properties"]["guidance"]["anyOf"])
            message = {"answer": "Of course. Would you like me to explain what is on this screen?",
                       "guidance": None}
            return httpx.Response(200, json={"choices": [{"message": {"content": json.dumps(message)}}]})

        async with httpx.AsyncClient(transport=httpx.MockTransport(send)) as client:
            trace = {}
            outcome, reply = await Router((GROQ,), client).assist_traced(AssistRequest.model_validate(data), trace)
        self.assertEqual((outcome, reply.intent, reply.target), ("ok", "ANSWER", None))
        self.assertIn("explain", reply.answer)
        self.assertEqual((trace["provider"], trace["attempts"], trace["result"]), ("groq", 1, "validated"))

    async def test_unknown_screen_and_truncated_provider_still_allow_plain_urdu_conversation(self):
        data = contextual_question()
        data.update(query="Mujhe nayi app khol kar samajh nahin aa raha", language="ur-PK")
        data["context"].update(screen="UNKNOWN", controls=[], screen_items=None)

        def send(request):
            if request.url.host.startswith("generativelanguage"):
                return httpx.Response(200, json={"candidates": [{"finishReason": "MAX_TOKENS"}]})
            # The helpful answer survives a made-up highlight and malformed optional guidance.
            message = {"answer": "ضرور، میں آپ کی مدد کر سکتی ہوں۔ آپ کہاں سے شروع کرنا چاہیں گے؟",
                       "screen_ref": "bad id", "goal": "INVENTED"}
            return httpx.Response(200, json={"choices": [{"message": {"content": json.dumps(message)}}]})

        async with httpx.AsyncClient(transport=httpx.MockTransport(send)) as client:
            trace = {}
            outcome, reply = await Router((GEMINI, GROQ), client).assist_traced(AssistRequest.model_validate(data), trace)
        self.assertEqual((outcome, reply.intent, reply.screen_ref, reply.goal), ("ok", "ANSWER", None, None))
        self.assertEqual((trace["provider"], trace["attempts"]), ("groq", 2))

    def test_unknown_screen_rejects_invented_layout_but_accepts_general_advice(self):
        data = contextual_question()
        data["context"].update(screen="UNKNOWN", controls=[])
        request = AssistRequest.model_validate(data)
        guessed, repairs = validate_decision(Decision(answer="The pickup box is at the top."), request)
        self.assertFalse(grounded(guessed, request))
        self.assertEqual(repairs, ["unobserved_screen_claim"])
        uncertainty = Decision(answer="I can help you work it out. What labels do you see?")
        checked, _ = validate_decision(uncertainty, request)
        self.assertEqual(checked.answer, uncertainty.answer)

    async def test_general_screen_uses_the_same_provider_fallback_with_compact_evidence(self):
        data = contextual_question()
        data["query"] = "Where is dark mode?"
        entry = {"id": "e123456789abc", "topic": "DARK_THEME", "role": "BUTTON",
                 "enabled": True, "selected": False, "pointable": True}
        data["context"].update(screen="UNKNOWN", controls=[], screen_items=[entry], screen_age_ms=75)
        seen = []

        def transport(req):
            body = json.loads(req.content)
            if "generativelanguage" in req.url.host:
                seen.append(json.loads(body["contents"][0]["parts"][0]["text"]))
                return httpx.Response(403)
            seen.append(json.loads(body["messages"][1]["content"]))
            schema = body["response_format"]["json_schema"]["schema"]
            self.assertEqual(set(schema["properties"]), {"answer", "screen_ref"})
            return success(req, answer="The dark theme option is visible.", screen_ref=entry["id"])

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            status, result = await Router((GEMINI, GROQ), client).assist(AssistRequest.model_validate(data))
        self.assertEqual(status, "ok")
        self.assertEqual(result.screen_ref, entry["id"])
        self.assertEqual(seen[0], seen[1])
        self.assertEqual(seen[0]["memory"]["journey"]["destination"], "UNIVERSITY")
        self.assertNotIn("bounds", json.dumps(seen))

    def test_general_reference_must_be_unique_enabled_and_current(self):
        data = contextual_question()
        data["context"].update(screen="UNKNOWN", controls=[], screen_items=[
            {"id": "e123456789abc", "topic": "SUPPORT", "role": "BUTTON",
             "enabled": True, "selected": False, "pointable": True},
            {"id": "e123456789abd", "topic": "SUPPORT", "role": "BUTTON",
             "enabled": False, "selected": False, "pointable": False},
        ])
        request = AssistRequest.model_validate(data)
        for reference in ("e123456789abc", "e123456789abd", "e123456789abe"):
            proposed = Decision(answer="The screen shows help options.", screen_ref=reference)
            self.assertFalse(grounded(proposed, request))
            clean, _ = validate_decision(proposed, request)
            self.assertIsNone(clean.screen_ref)

    async def test_contextual_timeout_gives_the_other_provider_a_turn_before_the_next_model(self):
        called = []

        async def transport(req):
            called.append(req.url.host)
            if req.url.host == "generativelanguage.googleapis.com":
                await asyncio.sleep(1)
            return success(req, intent="RECOMMEND", goal=None, vehicle=None, ac_required=None, budget_pkr=None)

        request = AssistRequest.model_validate(contextual_question())
        start = time.monotonic()
        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            status, _ = await Router((GEMINI, GROQ), client, deadline=0.35, timeout=0.08).assist(request)
        self.assertEqual(status, "ok")
        self.assertEqual(called, ["generativelanguage.googleapis.com", "api.groq.com"])
        self.assertLess(time.monotonic() - start, 0.35)

    async def test_contextual_followup_passes_the_same_history_to_both_providers(self):
        data = contextual_question()
        data["language"] = "ur-PK"
        data["query"] = "اگر میں ۱۰۰ اور لگا لوں؟"
        seen = []

        def transport(req):
            body = json.loads(req.content)
            if "generativelanguage" in req.url.host:
                context = json.loads(body["contents"][0]["parts"][0]["text"])
                seen.append(context)
                return httpx.Response(403)
            context = json.loads(body["messages"][1]["content"])
            seen.append(context)
            nested = body["response_format"]["json_schema"]["schema"]["$defs"]["JourneyUpdate"]
            self.assertEqual(set(nested["required"]), set(nested["properties"]))
            return success(req, budget_pkr=100, ac_required=None, vehicle=None, goal=None,
                           journey={"kind": "QUESTION", "budget_delta": 100, "hypothetical": True})

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            status, result = await Router((GEMINI, GROQ), client).assist(AssistRequest.model_validate(data))
        self.assertEqual(status, "ok")
        self.assertEqual(len(seen), 2)
        self.assertEqual(seen[0], seen[1])
        self.assertEqual(seen[0]["memory"]["journey"]["history"], data["memory"]["journey"]["history"])
        self.assertEqual(seen[0]["memory"]["journey"]["destination"], "UNIVERSITY")
        self.assertNotIn("session_id", seen[0])
        self.assertEqual(result.journey.budget_delta, 100)
        self.assertTrue(result.journey.hypothetical)
        self.assertIsNone(result.budget_pkr)

    def test_inferred_comfort_cannot_reclassify_a_trip_as_ac_required(self):
        data = contextual_question()
        data["query"] = "The heat is getting to me."
        output, _ = validate_decision(Decision.model_validate(decision(
            goal="AC_CAR", budget_pkr=None, vehicle="CAR", journey={"kind": "PREFERENCE", "preferences": ["COOL"]},
        )), AssistRequest.model_validate(data))
        self.assertEqual(output.journey.preferences, ["COOL"])
        self.assertEqual(output.goal, "BOOK")
        self.assertIsNone(output.ac_required)
        self.assertIsNone(output.vehicle)

    def test_english_comfort_reply_drops_roman_urdu_prose_but_keeps_soft_preferences(self):
        data = contextual_question()
        data["query"] = "The heat is getting to me."
        output, _ = validate_decision(Decision(intent="COMFORT", answer="A/C wali gaari chun letay hain.", journey={
            "kind": "PREFERENCE", "preferences": ["COOL"],
        }), AssistRequest.model_validate(data))
        self.assertEqual(output.intent, "RECOMMEND")
        self.assertIsNone(output.answer)
        self.assertEqual(output.journey.preferences, ["COOL"])

    def test_relative_what_if_repairs_a_model_that_mistakes_it_for_a_new_limit(self):
        data = contextual_question()
        data.update(language="ur-PK", query="اگر میں اپنے بجٹ میں ۱۰۰ روپے اور رکھوں تو؟")
        request = AssistRequest.model_validate(data)
        output, _ = validate_decision(Decision(intent="EXPLAIN", target="CURRENT_FARE", budget_pkr=100, journey={
            "kind": "PREFERENCE", "budget_delta": 100, "hypothetical": False,
        }), request)
        self.assertEqual(output.intent, "RECOMMEND")
        self.assertIsNone(output.budget_pkr)
        self.assertIsNone(output.target)
        self.assertEqual(output.journey.budget_delta, 100)
        self.assertTrue(output.journey.hypothetical)
        self.assertTrue(grounded(output, request))
        data["query"] = "میرا بجٹ ۶۰۰ روپے ہے اور اے سی بھی چاہیے۔"
        absolute, _ = validate_decision(Decision(intent="PREFERENCES", budget_pkr=600, ac_required=True,
                                                journey={"kind": "PREFERENCE"}), AssistRequest.model_validate(data))
        self.assertEqual(absolute.budget_pkr, 600)
        self.assertIsNone(absolute.journey.budget_delta)

    def test_ambiguous_or_unseen_ride_choice_cannot_change_user_selection(self):
        data = contextual_question()
        data["query"] = "I'll take that one"
        output, _ = validate_decision(Decision(intent="CHOICE", rides=["r1234abcd"], journey={
            "kind": "CHOICE", "action": "SELECT_RIDE",
        }), AssistRequest.model_validate(data))
        self.assertEqual(output.intent, "CLARIFY")
        self.assertEqual(output.clarification, "REFERENCE")
        self.assertEqual(output.journey.action, "NONE")

    async def test_urdu_voice_uses_aoede_on_both_models_and_records_the_provider_outcome(self):
        calls = []
        wav = b"RIFF" + b"\0" * 4 + b"WAVE" + b"\0" * 45

        def transport(request):
            payload = json.loads(request.content)
            calls.append(payload["model"])
            self.assertEqual(payload["generation_config"]["speech_config"], [{"voice": "Aoede"}])
            if len(calls) == 1:
                return httpx.Response(429)
            return httpx.Response(200, json={"steps": [{"type": "model_output", "content": [
                {"type": "audio", "data": base64.b64encode(wav).decode()},
            ]}]})

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            with patch.dict("os.environ", {"GEMINI_API_KEY": "test-only-key", "SAHULAT_URDU_TTS": "true"}):
                voice = configured_voice(client)
                self.assertEqual(await voice.speak("اگلی اسکرین کھولیں۔"), wav)
        self.assertEqual(calls, list(MODELS))
        attempts = voice.diagnostics()["recent_attempts"]
        self.assertEqual([entry["outcome"] for entry in attempts], ["rejected", "ok"])
        self.assertEqual(attempts[0]["http"], 429)

    async def test_urdu_voice_does_not_retry_a_credential_failure(self):
        async with httpx.AsyncClient(transport=httpx.MockTransport(lambda _: httpx.Response(403))) as client:
            with patch.dict("os.environ", {"GEMINI_API_KEY": "test-only-key", "SAHULAT_URDU_TTS": "true"}):
                voice = configured_voice(client)
                self.assertIsNone(await voice.speak("اگلی اسکرین کھولیں۔"))
        attempts = voice.diagnostics()["recent_attempts"]
        self.assertEqual(len(attempts), 1)
        self.assertEqual(attempts[0]["http"], 403)

    def test_explicit_urdu_control_keeps_prose_and_recovers_the_semantic_target(self):
        data = question()
        data.update(language="ur-PK", query="رقم کے ساتھ جو مائنس والا بٹن ہے، وہ کس کام آتا ہے؟")
        data["context"]["controls"] += ["DECREASE_FARE"]
        request = AssistRequest.model_validate(data)
        raw = Decision(answer="مائنس والا بٹن آپ کی پیشکش کم کرتا ہے۔")
        result, _ = validate_decision(raw, request)
        self.assertEqual(result.intent, "EXPLAIN")
        self.assertEqual(result.target, "DECREASE_FARE")
        self.assertEqual(result.answer, raw.answer)

        data["context"]["controls"] = []
        result, _ = validate_decision(raw, AssistRequest.model_validate(data))
        self.assertEqual(result.intent, "ANSWER")
        self.assertIsNone(result.target)

    async def route(self, transport, providers=(GEMINI, GROQ), **options):
        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            router = Router(providers, client, **options)
            status, returned = await router.assist(AssistRequest.model_validate(question()))
            return status, returned, await router.availability()

    async def test_all_fallback_layers_and_payload_privacy(self):
        calls = []

        def transport(req):
            calls.append(req.url.path)
            body = json.loads(req.content)
            if "generativelanguage" in req.url.host:
                self.assertEqual(req.headers["x-goog-api-key"], GEMINI.key)
                self.assertIn("responseJsonSchema", body["generationConfig"])
            else:
                self.assertTrue(body["response_format"]["json_schema"]["strict"])
            contents = req.content.decode()
            self.assertNotIn("session_id", contents)
            self.assertNotIn("request_id", contents)
            if len(calls) == 1:
                return httpx.Response(429, headers={"Retry-After": "90"}, json={"error": "limit"})
            if len(calls) == 2:
                return success(req, unknown_field=True)
            if len(calls) in (3, 4):
                return httpx.Response(503, json={"error": {"message": "model overloaded"}})
            return success(req)

        status, output, health = await self.route(transport)
        self.assertEqual(status, "ok")
        self.assertEqual(output.budget_pkr, 400)
        self.assertEqual(len(calls), 5)
        self.assertIn("flash-next", calls[1])
        self.assertEqual(health["gemini"]["flash"], "cooldown")
        self.assertEqual(health["gemini"]["flash-next"], "eligible")
        self.assertEqual(health["groq"]["openai/gpt-oss-20b"], "eligible")

    async def test_followup_can_answer_without_usable_visual_fields(self):
        data = question()
        data["query"] = "Aur agar driver mana kar de?"
        data["memory"]["previous_answer"] = "A lower offer may be less attractive to drivers."
        reply = "The driver can decline the offer. You can wait for another driver to respond."

        def transport(req):
            payload = json.loads(req.content)
            context = json.loads(payload["contents"][0]["parts"][0]["text"])
            self.assertEqual(context["query"], data["query"])
            self.assertEqual(context["memory"]["previous_answer"], data["memory"]["previous_answer"])
            return success(req, intent="ANSWER", answer=reply, target="UNKNOWN_CONTROL", rides=["unknown"],
                           budget_pkr=None, goal=None, vehicle=None, ac_required=None)

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            outcome, result = await Router((GEMINI,), client).assist(AssistRequest.model_validate(data))
        self.assertEqual(outcome, "ok")
        self.assertEqual(result.answer, reply)
        self.assertIsNone(result.target)
        self.assertEqual(result.rides, [])

    async def test_unverified_answer_falls_back_to_next_model(self):
        data = question()
        data["query"] = "Why might an AC ride cost more?"
        responses = [
            {"intent": "ANSWER", "answer": "The fare is 400 rupees right now."},
            {"intent": "ANSWER", "answer": "Cooling and vehicle type can affect the price."},
        ]

        def transport(req):
            return success(req, budget_pkr=None, **responses.pop(0))

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            outcome, result = await Router((GEMINI,), client).assist(AssistRequest.model_validate(data))
        self.assertEqual(outcome, "ok")
        self.assertEqual(len(responses), 0)
        self.assertEqual(result.answer, "Cooling and vehicle type can affect the price.")

    def test_validation_preserves_the_useful_sentence_and_removes_the_app_prediction(self):
        data = question()
        data["query"] = "What if the driver declines?"
        raw = Decision(answer="Another driver may still respond. The app will show a new ride.", target="CURRENT_FARE")
        validated, changes = validate_decision(raw, AssistRequest.model_validate(data))
        self.assertEqual(validated.answer, "Another driver may still respond.")
        self.assertIsNone(validated.target)
        self.assertEqual(changes, ["answer", "target"])

        data["language"] = "ur-PK"
        validated, _ = validate_decision(raw, AssistRequest.model_validate(data))
        self.assertFalse(grounded(validated, AssistRequest.model_validate(data)))

    def test_verified_budget_preference_can_be_acknowledged_by_phone(self):
        data = question()
        data["query"] = "Please remember my maximum is 600 rupees."
        request = AssistRequest.model_validate(data)
        validated, _ = validate_decision(Decision(
            intent="PREFERENCES", answer="Your budget is 600 rupees.", vehicle="ANY", ac_required=False,
        ), request)
        self.assertIsNone(validated.answer)
        self.assertEqual(validated.budget_pkr, 600)
        self.assertIsNone(validated.vehicle)
        self.assertIsNone(validated.ac_required)
        self.assertTrue(grounded(validated, request))

    async def test_auth_and_provider_outage_open_circuit(self):
        for error in (401, 502):
            calls = []

            def transport(req):
                calls.append(req.url.host)
                return httpx.Response(error) if len(calls) == 1 else success(req)
            status, _, health = await self.route(transport)
            self.assertEqual(status, "ok")
            self.assertEqual(len(calls), 2)
            self.assertEqual(set(health["gemini"].values()), {"cooldown"})

    async def test_project_quota_skips_provider(self):
        calls = []

        def transport(req):
            calls.append(req.url.host)
            if len(calls) == 1:
                return httpx.Response(429, json={"error": {"message": "project-wide limit"}})
            return success(req)
        self.assertEqual((await self.route(transport))[0], "ok")
        self.assertEqual(len(calls), 2)

    async def test_refusal_has_no_fallback(self):
        calls = []

        def transport(req):
            calls.append(req)
            return httpx.Response(200, json={"promptFeedback": {"blockReason": "SAFETY"}})

        self.assertEqual((await self.route(transport))[0], "refused")
        self.assertEqual(len(calls), 1)

    async def test_invalid_schema_and_unsupported_budget_fall_back(self):
        calls = []

        def transport(req):
            calls.append(req)
            if len(calls) == 1:
                return success(req, instruction="untrusted")
            if len(calls) == 2:
                return success(req, budget_pkr=999)
            return success(req)
        status, result, health = await self.route(transport)
        self.assertEqual(status, "ok")
        self.assertEqual(result.budget_pkr, 400)
        self.assertEqual(len(calls), 2)
        self.assertEqual(set(health["gemini"].values()), {"eligible"})

    async def test_roman_urdu_budget_survives_an_omitted_model_field(self):
        data = question()
        data["query"] = "Mere paas ۴۰۰ rupay hain aur AC wali gari chahiye"
        self.assertEqual(stated_budget(data["query"]), 400)
        self.assertIsNone(stated_budget("Compare 400 rupees and 300 rupees"))
        self.assertIsNone(stated_budget("I have 400.50 rupees"))

        def transport(req):
            wire = req.content.decode()
            self.assertIn("stated_budget_pkr", wire)
            self.assertNotIn("۴۰۰", wire)
            return success(req, budget_pkr=None, vehicle=None)

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            outcome, result = await Router((GEMINI,), client).assist(AssistRequest.model_validate(data))
            self.assertEqual(outcome, "ok")
            self.assertEqual(result.budget_pkr, 400)
            self.assertEqual(result.vehicle, "CAR")

    async def test_deadline_cancels_attempt(self):
        stopped = asyncio.Event()

        async def transport(req):
            try:
                await asyncio.sleep(5)
            finally:
                stopped.set()
        start = time.monotonic()
        status, _, health = await self.route(transport, timeout=1, deadline=0.05)
        self.assertEqual(status, "offline")
        self.assertEqual(health["gemini"]["flash"], "eligible")
        self.assertTrue(stopped.is_set())
        self.assertLess(time.monotonic() - start, 0.5)

    async def test_explicit_cancellation_cancels_provider(self):
        started = asyncio.Event()
        stopped = asyncio.Event()

        async def transport(req):
            started.set()
            try:
                await asyncio.sleep(5)
            finally:
                stopped.set()
        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            task = asyncio.create_task(Router((GEMINI,), client).assist(AssistRequest.model_validate(question())))
            await started.wait()
            task.cancel()
            with self.assertRaises(asyncio.CancelledError):
                await task
        self.assertTrue(stopped.is_set())

    async def test_diagnostics_distinguish_a_provider_cooldown_from_a_model_cooldown(self):
        def transport(req):
            if "generativelanguage" in req.url.host:
                return httpx.Response(503, json={"error": {"message": "service outage"}})
            if json.loads(req.content)["model"] == GROQ.models[0]:
                return httpx.Response(429)
            return success(req, intent="WHY_RECOMMEND", budget_pkr=None)

        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            router = Router((GEMINI, GROQ), client)
            outcome, result = await router.assist(AssistRequest.model_validate(question()))
            self.assertEqual(outcome, "ok")
            self.assertEqual(result.intent, "WHY_RECOMMEND")
            details = await router.cooldown_details()
            self.assertEqual(details["gemini"]["*"]["reason"], "outage")
            self.assertEqual(details["groq"][GROQ.models[0]]["reason"], "quota")
            self.assertNotIn(GROQ.models[1], details["groq"])

    async def test_cooldown_honored_then_recovers(self):
        calls = []

        def transport(req):
            calls.append(req.url.path)
            return httpx.Response(429) if len(calls) == 1 else success(req)
        provider = Provider("gemini", "mock-only", ("one",))
        async with httpx.AsyncClient(transport=httpx.MockTransport(transport)) as client:
            router = Router((provider,), client, cooldown=0.025)
            data = AssistRequest.model_validate(question())
            self.assertEqual((await router.assist(data))[0], "offline")
            self.assertEqual((await router.assist(data))[0], "offline")
            self.assertEqual(len(calls), 1)
            await asyncio.sleep(0.04)
            self.assertEqual((await router.assist(data))[0], "ok")
            self.assertEqual(len(calls), 2)


class EndpointTests(unittest.TestCase):
    def test_unknown_screen_is_accepted_without_accessibility_evidence(self):
        class AnswerRouter:
            async def assist(self, request):
                return "ok", Decision(answer="Sure. What would you like help with?")

        data = question()
        data["context"].update(screen="UNKNOWN", controls=[])
        with TestClient(create_app(AnswerRouter(), token=TOKEN)) as client:
            response = client.post("/assist", json=data, headers=HEADERS | {"X-Sahulat-Conversation": "4"})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["conversation_api"], 4)
        self.assertEqual(response.json()["decision"]["answer"], "Sure. What would you like help with?")

    def test_speech_endpoint_accepts_guidance_and_rejects_private_or_oversized_text(self):
        sent = []

        async def audio(text):
            sent.append(text)
            return b"wave-test"

        prose = "کرایہ دیکھنے کے لیے اگلی اسکرین کھولیں۔"
        with TestClient(create_app(Router((), None), token=TOKEN, urdu_voice=UrduVoice(audio))) as client:
            self.assertEqual(client.post("/speech/urdu", content=prose.encode()).status_code, 401)
            response = client.post("/speech/urdu", content=prose.encode(), headers=HEADERS)
            self.assertEqual(response.content, b"wave-test")
            self.assertEqual(client.post("/speech/urdu", content="فون 03123456789".encode(),
                                         headers=HEADERS).status_code, 404)
            self.assertEqual(client.post("/speech/urdu", content=b"a" * 1281, headers=HEADERS).status_code, 413)
            self.assertEqual(sent, [prose])

    def test_urdu_speech_is_opt_in_and_uses_a_single_prevalidated_answer(self):
        prose = "ڈرائیور کم کرایے کی پیشکش رد کر سکتا ہے۔"
        requested = []

        async def audio(text):
            requested.append(text)
            return b"audio-test"

        class AnswerRouter:
            async def assist(self, _question):
                return "ok", Decision(answer=prose)

        headers = HEADERS | {"X-Sahulat-Conversation": "2"}
        sample = question()
        sample.update(language="ur-PK", query="اگر کرایہ کم ہو تو کیا ہو گا؟")
        with TestClient(create_app(AnswerRouter(), token=TOKEN, guest_help=True, urdu_voice=UrduVoice(audio))) as client:
            self.assertNotIn("speech_ticket", client.post("/assist", json=sample, headers=headers).json())
            enabled = headers | {"X-Sahulat-Urdu-Voice": "1"}
            response = client.post("/assist", json=sample, headers=enabled).json()
            key = {"X-Sahulat-Speech-Ticket": response["speech_ticket"]}
            self.assertEqual(client.post("/speech", headers=key).status_code, 404)
            response = client.post("/speech", headers=key | HEADERS)
            self.assertEqual(response.content, b"audio-test")
            self.assertEqual(response.headers["cache-control"], "no-store")
            self.assertEqual(client.post("/speech", headers=key | HEADERS).status_code, 404)
            self.assertEqual(requested, [prose])

    def test_response_version_keeps_older_apps_compatible(self):
        class AnswerRouter:
            async def assist(self, _question):
                return "ok", Decision(answer="A driver can decline a fare offer.")

        with TestClient(create_app(AnswerRouter(), token=TOKEN)) as client:
            old = client.post("/assist", json=question(), headers=HEADERS).json()["decision"]
            self.assertEqual(old["intent"], "UNAVAILABLE")
            self.assertNotIn("answer", old)
            new = client.post("/assist", json=question(),
                              headers=HEADERS | {"X-Sahulat-Conversation": "2"}).json()["decision"]
            self.assertEqual(new["intent"], "ANSWER")
            self.assertEqual(new["answer"], "A driver can decline a fare offer.")
            self.assertNotIn("journey", new)
            contextual = client.post("/assist", json=contextual_question(),
                                     headers=HEADERS | {"X-Sahulat-Conversation": "3"}).json()["decision"]
            self.assertIn("journey", contextual)

    def test_auth_schema_limits_privacy_and_offline(self):
        router = Router((), None)
        with TestClient(create_app(router, token=TOKEN)) as client:
            self.assertEqual(client.get("/health").json(), {"status": "ok"})
            self.assertEqual(client.get("/health", headers=HEADERS).json()["providers"], {})
            self.assertEqual(client.post("/assist", json=question()).status_code, 401)
            invalid = question()
            invalid["context"]["destination"] = "private test marker"
            response = client.post("/assist", headers=HEADERS, json=invalid)
            self.assertEqual(response.status_code, 422)
            self.assertNotIn("private test marker", response.text)
            denied = question()
            denied["query"] = "My phone number is 0300 1234567"
            response = client.post("/assist", headers=HEADERS, json=denied).json()
            self.assertEqual(response["outcome"], "private")
            self.assertNotIn("0300", str(response))
            self.assertEqual(client.post("/assist", headers=HEADERS, content=b" " * 13000).status_code, 413)
            response = client.post("/assist", headers=HEADERS, json=question()).json()
            self.assertEqual(response["outcome"], "offline")
            self.assertEqual(response["screen_version"], 1)

    def test_rate_limit(self):
        with TestClient(create_app(Router((), None), token=TOKEN, requests_per_minute=1)) as client:
            self.assertEqual(client.post("/assist", headers=HEADERS, json=question()).status_code, 200)
            self.assertEqual(client.post("/assist", headers=HEADERS, json=question()).status_code, 429)

    def test_guest_route_is_opt_in_and_limited(self):
        router = Router((), None)
        with TestClient(create_app(router, token=TOKEN, guest_help=False)) as client:
            self.assertEqual(client.post("/guest/assist", json=question()).status_code, 404)
        with TestClient(create_app(router, token=TOKEN, guest_help=True)) as client:
            self.assertEqual(client.post("/assist", json=question()).status_code, 401)
            private = question()
            private["query"] = "My phone number is 0300 1234567"
            self.assertEqual(client.post("/guest/assist", json=private).json()["outcome"], "private")
            for _ in range(4):
                result = client.post("/guest/assist", json=question())
                self.assertEqual(result.status_code, 200)
                self.assertEqual(result.json()["outcome"], "offline")
            self.assertEqual(client.post("/guest/assist", json=question(),
                                         headers={"X-Forwarded-For": "192.0.2.50"}).status_code, 429)

    def test_hidden_ride_and_unavailable_control_are_not_grounded(self):
        payload = question()
        payload["context"]["rides"] = [
            {"id": "r12345678", "vehicle": "CAR", "ac": "YES", "fare": None, "visible": False, "selected": False}
        ]
        current = AssistRequest.model_validate(payload)
        self.assertTrue(grounded(Decision(**decision(rides=["r12345678"])), current))
        self.assertFalse(grounded(Decision(**decision(target="AUTO_ACCEPT")), current))

    def test_exact_reported_budget_query_repairs_a_selected_ride_reply(self):
        for query in ("600 ka budget hai, options batao.", "Which rides can I afford with 600 rupees?",
                      "Mere paas chhe sau rupay hain, options batao.", "چھ سو کا بجٹ ہے، سواریاں بتائیں"):
            with self.subTest(query=query):
                payload = question()
                payload["query"] = query
                incoming = AssistRequest.model_validate(payload)
                bad = Decision(**decision(intent="BUDGET", target="FIND_DRIVERS", budget_pkr=60,
                                          rides=["r12345678"]))
                repaired, fields = validate_decision(bad, incoming)
                self.assertEqual(repaired.intent, "OPTIONS")
                self.assertEqual(repaired.budget_pkr, 600)
                self.assertIsNone(repaired.target)
                self.assertEqual(repaired.rides, [])
                self.assertTrue(grounded(repaired, incoming))
                self.assertIn("target", fields)

    def test_option_response_handles_more_than_two_observed_rides(self):
        payload = question()
        options = ["r11111111", "r22222222", "r33333333"]
        payload["context"]["rides"] = [
            {"id": ride, "vehicle": "CAR", "ac": "UNKNOWN", "fare": None,
             "visible": index != 2, "selected": False}
            for index, ride in enumerate(options)
        ]
        incoming = AssistRequest.model_validate(payload)
        self.assertTrue(grounded(Decision(**decision(intent="OPTIONS", rides=options)), incoming))
        minimal = Decision.model_validate({"intent": "CONTEXT_HELP"})
        self.assertTrue(grounded(minimal, incoming))
