import asyncio
import base64
import binascii
import json
import os
import re
import secrets
import time

import httpx

from schemas import PRIVATE_QUERY, safe_explanation

MAX_WAV_BYTES = 768_000
TICKET_TTL = 25
MODEL = "gemini-3.8-flash-lite-tts"
VOICE = "Aoede"


class UrduVoice:
    def __init__(self, synthesize=None):
        self.synthesize = synthesize
        self.tickets = {}
        self.capacity = asyncio.Semaphore(4)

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

    async def synthesize(text):
        spoken = re.sub(r"\bA\s*[/.-]?\s*C\b", "اے سی", text, flags=re.IGNORECASE)
        payload = {
            "model": MODEL, "store": False,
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

    return UrduVoice(synthesize)
