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
from fastapi import FastAPI, HTTPException, Request
from pydantic import ValidationError

from providers import Router, configured_providers
from schemas import AssistRequest, PRIVATE_QUERY

MAX_BODY = 12_288


def timing(name, default, minimum, maximum):
    value = float(os.getenv(name, str(default)))
    if not minimum <= value <= maximum:
        raise ValueError(f"{name} must be between {minimum} and {maximum} seconds.")
    return value


def create_app(router=None, *, token=None, requests_per_minute=20, concurrency=4):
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
            app.state.active = asyncio.Semaphore(concurrency)
            yield

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)

    def authorized(request):
        bearer = request.headers.get("authorization", "").encode()
        return secrets.compare_digest(bearer, f"Bearer {app.state.token}".encode())

    @app.get("/health")
    async def health(request: Request):
        details = await app.state.router.availability() if authorized(request) else None
        return {"status": "ok"} if details is None else {"status": "ok", "providers": details}

    @app.post("/assist")
    async def assist(request: Request):
        if not authorized(request):
            raise HTTPException(401, "Unauthorized")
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

            if PRIVATE_QUERY.search(question.query):
                outcome, decision = "private", None
            else:
                async def disconnected():
                    while (await request.receive())["type"] != "http.disconnect":
                        continue

                processing = asyncio.create_task(app.state.router.assist(question))
                connection = asyncio.create_task(disconnected())
                try:
                    done, _ = await asyncio.wait((processing, connection), return_when=asyncio.FIRST_COMPLETED)
                    if connection in done:
                        raise HTTPException(499, "Request cancelled")
                    outcome, decision = processing.result()
                finally:
                    for task in (processing, connection):
                        if not task.done():
                            task.cancel()
                    await asyncio.gather(processing, connection, return_exceptions=True)
            return {"request_id": question.request_id, "session_id": question.session_id,
                    "screen_version": question.screen_version, "outcome": outcome,
                    "decision": decision.model_dump(mode="json") if decision else None}

    return app


app = create_app()
