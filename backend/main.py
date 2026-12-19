import asyncio
import math
import os
import secrets
import time
from collections import deque
from contextlib import asynccontextmanager
from pathlib import Path

import httpx
from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException, Request, Response
from pydantic import ValidationError

from providers import Router, configured_providers
from schemas import AssistRequest, PRIVATE_QUERY
from urdu_voice import configured_voice

MAX_BODY = 12_288
CONVERSATION_API = 4


def timing(name, default, minimum, maximum):
    value = float(os.getenv(name, str(default)))
    if not minimum <= value <= maximum:
        raise ValueError(f"{name} must be between {minimum} and {maximum} seconds.")
    return value


def create_app(router=None, *, token=None, requests_per_minute=20, concurrency=4, guest_help=None, urdu_voice=None):
    @asynccontextmanager
    async def lifespan(app):
        load_dotenv(Path(__file__).with_name(".env"))
        access_token = token if token is not None else os.getenv("SAHULAT_BACKEND_TOKEN", "")
        if len(access_token) < 24:
            raise RuntimeError("Set SAHULAT_BACKEND_TOKEN to a random token of at least 24 characters.")
        async with httpx.AsyncClient(follow_redirects=False, trust_env=False) as client:
            app.state.router = router or Router(
                configured_providers(), client,
                deadline=timing("SAHULAT_DEADLINE", 13, 1, 15),
                timeout=timing("SAHULAT_MODEL_TIMEOUT", 4, 0.5, 8),
                cooldown=timing("SAHULAT_COOLDOWN", 60, 1, 3600),
            )
            app.state.token = access_token
            app.state.recent = deque()
            app.state.guest_help = guest_help if guest_help is not None else (
                os.getenv("SAHULAT_PUBLIC_HELP", "").lower() == "true"
            )
            app.state.guest_recent = deque()
            app.state.active = asyncio.Semaphore(concurrency)
            app.state.urdu_voice = urdu_voice if urdu_voice is not None else configured_voice(client)
            app.state.recent_speech = deque()
            yield

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)

    def authorized(request):
        bearer = request.headers.get("authorization", "").encode()
        return secrets.compare_digest(bearer, f"Bearer {app.state.token}".encode())

    @app.get("/health")
    async def health(request: Request):
        if not authorized(request):
            return {"status": "ok"}
        return {"status": "ok", "revision": os.getenv("RENDER_GIT_COMMIT"),
                "conversation_api": CONVERSATION_API, "guest_help": app.state.guest_help,
                "providers": await app.state.router.availability(),
                "cooldowns": await app.state.router.cooldown_details(),
                "urdu_voice": app.state.urdu_voice.diagnostics()}

    @app.post("/assist")
    async def assist(request: Request):
        if not authorized(request):
            raise HTTPException(401, "Unauthorized")
        return await answer(request)

    @app.post("/guest/assist")
    async def guest_assist(request: Request):
        if not app.state.guest_help:
            raise HTTPException(404, "Guest help is disabled")
        return await answer(request, guest=True)

    @app.post("/speech")
    async def speech(request: Request):
        guest = not authorized(request)
        if guest and not app.state.guest_help:
            raise HTTPException(401, "Unauthorized")
        key = request.headers.get("X-Sahulat-Speech-Ticket", "")
        if len(key) != 32:
            raise HTTPException(404, "Speech unavailable")
        wav = await while_connected(request, app.state.urdu_voice.fetch(key, guest=guest))
        if wav is None:
            raise HTTPException(404, "Speech unavailable")
        return Response(wav, media_type="audio/wav", headers={"Cache-Control": "no-store"})

    @app.post("/speech/urdu")
    async def urdu_instruction(request: Request):
        guest = not authorized(request)
        if guest and not app.state.guest_help:
            raise HTTPException(401, "Unauthorized")
        now = time.monotonic()
        recent = app.state.recent_speech
        while recent and recent[0][0] <= now - 600:
            recent.popleft()
        source = request.client.host if request.client else ""
        if len(recent) >= 180 or (guest and sum(
            host == source and timestamp > now - 600 for timestamp, host in recent
        ) >= 24):
            raise HTTPException(429, "Speech limit", headers={"Retry-After": "60"})
        recent.append((now, source))
        raw = bytearray()

        async def read():
            async for chunk in request.stream():
                raw.extend(chunk)
                if len(raw) > 1280:
                    raise HTTPException(413, "Speech request too large")
        try:
            await asyncio.wait_for(read(), 2)
            text = raw.decode("utf-8").strip()
        except (TimeoutError, UnicodeError):
            raise HTTPException(422, "Invalid speech request") from None
        wav = await while_connected(request, app.state.urdu_voice.speak(text))
        if wav is None:
            raise HTTPException(404, "Speech unavailable")
        return Response(wav, media_type="audio/wav", headers={"Cache-Control": "no-store"})

    async def while_connected(request, operation):
        async def disconnected():
            while (await request.receive())["type"] != "http.disconnect":
                continue

        processing = asyncio.create_task(operation)
        connection = asyncio.create_task(disconnected())
        try:
            done, _ = await asyncio.wait((processing, connection), return_when=asyncio.FIRST_COMPLETED)
            if connection in done:
                raise HTTPException(499, "Request cancelled")
            return processing.result()
        finally:
            for task in (processing, connection):
                if not task.done():
                    task.cancel()
            await asyncio.gather(processing, connection, return_exceptions=True)

    def claim_guest_slot(source, contextual):
        now = time.monotonic()
        recent = app.state.guest_recent
        while recent and recent[0][0] <= now - 86_400:
            recent.popleft()
        if len(recent) >= 40 or sum(
            entry == source and timestamp > now - 600 for timestamp, entry in recent
        ) >= (8 if contextual else 4):
            raise HTTPException(429, "Guest help limit", headers={"Retry-After": "600"})
        recent.append((now, source))

    async def answer(request, *, guest=False):
        recent = app.state.recent
        now = time.monotonic()
        while recent and recent[0] <= now - 60:
            recent.popleft()
        if len(recent) >= requests_per_minute:
            retry_after = max(1, math.ceil(recent[0] + 60 - now))
            raise HTTPException(429, "Try again shortly", headers={"Retry-After": str(retry_after)})
        if app.state.active.locked():
            raise HTTPException(429, "Try again shortly", headers={"Retry-After": "1"})
        recent.append(now)
        async with app.state.active:
            try:
                body = bytearray()
                async def read_body():
                    async for chunk in request.stream():
                        body.extend(chunk)
                        if len(body) > MAX_BODY:
                            raise HTTPException(413, "Request too large")
                await asyncio.wait_for(read_body(), 3)
            except asyncio.TimeoutError:
                raise HTTPException(408, "Request timed out") from None
            try:
                question = AssistRequest.model_validate_json(bytes(body))
            except ValidationError:
                raise HTTPException(422, "Invalid request") from None

            version = request.headers.get("X-Sahulat-Conversation")
            trace = {}
            if PRIVATE_QUERY.search(question.query):
                outcome, decision = "private", None
            else:
                if guest:
                    claim_guest_slot(request.client.host if request.client else "",
                                     version in {"3", "4"} and question.memory.journey is not None)

                traced = getattr(app.state.router, "assist_traced", None)
                operation = traced(question, trace) if traced else app.state.router.assist(question)
                outcome, decision = await while_connected(request, operation)
            conversation = version in {"2", "3", "4"}
            payload = {"request_id": question.request_id, "session_id": question.session_id,
                    "screen_version": question.screen_version, "outcome": outcome,
                    "decision": response_decision(decision, conversation, version in {"3", "4"},
                                                  question.context.screen_items is not None)}
            if version == "4" or request.headers.get("X-Sahulat-Trace") == "1":
                payload["conversation_api"] = CONVERSATION_API
                payload["diagnostics"] = trace
            if (conversation and question.language == "ur-PK" and request.headers.get("X-Sahulat-Urdu-Voice") == "1"
                    and decision and decision.answer and decision.intent in {"ANSWER", "EXPLAIN", "CONTEXT_HELP"}):
                ticket = app.state.urdu_voice.issue(decision.answer, guest=guest)
                if ticket:
                    payload["speech_ticket"] = ticket
            return payload

    return app


def response_decision(decision, conversation, contextual=False, general=False):
    if decision is None:
        return None
    if conversation:
        excluded = set() if contextual else {"journey"}
        if not general:
            excluded.add("screen_ref")
        return decision.model_dump(mode="json", exclude=excluded)
    data = decision.model_dump(mode="json", exclude={"answer", "pause_guidance", "consider_without_ac", "journey", "screen_ref"})
    if data["intent"] in {"ANSWER", "PREFERENCES"}:
        data["intent"] = "UNAVAILABLE"
    return data


app = create_app()
