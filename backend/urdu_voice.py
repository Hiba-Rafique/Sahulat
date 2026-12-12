import asyncio
import base64
import binascii
import json
import logging
import os
import re
import secrets
import time
from collections import deque

import httpx

from schemas import PRIVATE_QUERY, safe_explanation

MAX_WAV_BYTES = 768_000
TICKET_TTL = 25
MODELS = ("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts")
VOICE = "Aoede"
LOG = logging.getLogger("uvicorn.error")


class UrduVoice:
    def __init__(self, synthesize=None):
        self.synthesize = synthesize
        self.tickets = {}
        self.capacity = asyncio.Semaphore(4)
        self.attempts = deque(maxlen=4)

    def record(self, model, outcome, started, status=None):
        entry = {"model": model, "outcome": outcome, "elapsed_ms": round((time.monotonic() - started) * 1000)}
        if status is not None:
            entry["http"] = status
        self.attempts.append(entry)
        LOG.info("urdu_voice model=%s outcome=%s http=%s elapsed_ms=%d", model, outcome, status, entry["elapsed_ms"])

    def diagnostics(self):
        return {"enabled": self.synthesize is not None, "recent_attempts": list(self.attempts)}

    def issue(self, answer, *, guest):
        if self.synthesize is None or len(answer) > 260 or not safe_explanation(answer, "ur-PK"):
            return None
        now = time.monotonic()
        self.tickets = {key: value for key, value in self.tickets.items() if value[0] > now}
        if len(self.tickets) >= 64:
            return None
        key = secrets.token_urlsafe(24)
        self.tickets[key] = (now + TICKET_TTL, guest, answer)
        return key

    async def fetch(self, key, *, guest):
        if self.synthesize is None or self.capacity.locked():
            return None
        entry = self.tickets.get(key)
        if entry is None or entry[1] != guest:
            return None
        expires, _, text = self.tickets.pop(key)
        if expires <= time.monotonic():
            return None
        return await self.speak(text)

    async def speak(self, text):
        if (self.synthesize is None or self.capacity.locked() or not 1 <= len(text) <= 320
                or PRIVATE_QUERY.search(text)):
            return None
        try:
            async with self.capacity:
                return await asyncio.wait_for(self.synthesize(text), 4.5)
        except (TimeoutError, httpx.HTTPError, KeyError, ValueError, TypeError, binascii.Error):
            return None


def configured_voice(client):
    key = os.getenv("GEMINI_API_KEY", "")
    if os.getenv("SAHULAT_URDU_TTS", "").lower() != "true" or not key:
        return UrduVoice()

    voice = UrduVoice()

    async def attempt(text, model):
        spoken = re.sub(r"\bA\s*[/.-]?\s*C\b", "اے سی", text, flags=re.IGNORECASE)
        payload = {
            "model": model, "store": False,
            "input": [{"type": "user_input", "content": [{
                "type": "text", "text": spoken, "annotations": [{
                    "type": "speech_metadata", "style": "Warm, everyday Pakistani Urdu with natural short pauses",
                }],
            }]}],
            "response_format": {"type": "audio", "mime_type": "audio/wav", "sample_rate": 24000},
            "generation_config": {"speech_config": [{"voice": VOICE}]},
        }
        async with client.stream("POST", "https://generativelanguage.googleapis.com/v1beta/interactions",
                                 headers={"x-goog-api-key": key}, json=payload) as response:
            response.raise_for_status()
            raw = bytearray()
            async for chunk in response.aiter_bytes(chunk_size=8192):
                raw.extend(chunk)
                if len(raw) > MAX_WAV_BYTES * 2:
                    return None
        for step in json.loads(raw)["steps"]:
            if step.get("type") != "model_output":
                continue
            for part in step.get("content", []):
                if part.get("type") == "audio":
                    wav = base64.b64decode(part["data"], validate=True)
                    if 44 < len(wav) <= MAX_WAV_BYTES and wav[:4] == b"RIFF" and wav[8:12] == b"WAVE":
                        return wav
        return None

    async def synthesize(text):
        for model in MODELS:
            started = time.monotonic()
            try:
                audio = await attempt(text, model)
            except asyncio.CancelledError:
                voice.record(model, "cancelled_or_timed_out", started)
                raise
            except httpx.HTTPStatusError as error:
                status = error.response.status_code
                voice.record(model, "rejected", started, status)
                if status not in {404, 429, 500, 502, 503, 504}:
                    return None
                continue
            except httpx.TransportError:
                voice.record(model, "transport_error", started)
                continue
            except (KeyError, ValueError, TypeError, binascii.Error):
                voice.record(model, "invalid_audio_response", started)
                continue
            if audio is not None:
                voice.record(model, "ok", started)
                return audio
            voice.record(model, "missing_audio", started)
        return None

    voice.synthesize = synthesize
    return voice
