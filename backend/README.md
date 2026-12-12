# Sahulat online assistance

Sahulat handles explicit guidance controls locally. With online help enabled, it sends contextual questions to this FastAPI service. Gemini and Groq can return a conversational answer in English or Urdu, with optional ride references and a highlight. Android calculates live prices, savings and budget checks from the observed screen. An answer can stand on its own without advancing guidance.

The current Android build requests the conversational format with the `X-Sahulat-Conversation: 2` header. For a deployed test, update the Render service and install the new debug APK. Requests from older Android builds still receive the earlier response format.

## Optional Urdu voice

To offer Aoede, set `SAHULAT_URDU_TTS=true` on the backend with the existing `GEMINI_API_KEY`. Use a Gemini free-tier project to test without paid usage. Aoede is the default for Urdu and predominantly Urdu speech, including local guidance with Online help turned off. Users can turn off the online voice in Voice settings. Android Urdu handles missing or slow cloud speech. English keeps its Android voice.

The phone sends only the text to speak. For route addresses it substitutes a reference to the location on screen. It splits long replies into short parts and starts playing as soon as the first part is ready. Replay audio stays in memory, while a bounded device cache keeps common non-sensitive instructions available offline.

## Run locally on Windows

From the project root in PowerShell:

```powershell
Set-Location .\backend
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
Copy-Item .env.example .env
.\.venv\Scripts\python.exe -c "import secrets; print(secrets.token_urlsafe(32))"
code .env
```

Paste the generated value into `SAHULAT_BACKEND_TOKEN`. Enter your provider keys in `GEMINI_API_KEY` and `GROQ_API_KEY`. Each provider requires one key for all of its models. Remove a key or its model list to disable that provider. You can leave both keys blank to test the offline path. The server loads the environment from `backend/.env`, with process environment variables taking precedence.

The example orders `gemini-3.8-flash`, `gemini-3.6-flash`, `gemini-3.5-flash-lite`, `openai/gpt-oss-120b`, and `openai/gpt-oss-20b`. The model lists are explicit opt-ins. Check access and quotas in your accounts before adding keys. For cost-free operation, use a Gemini project without paid billing and your Groq free-plan credentials. Configuring a paid project can incur charges even if a model is listed on a free tier. Gemini lists free standard text input and output for these IDs, and Groq lists free-plan limits for both GPT-OSS models. Gemini's free-tier policy allows submitted content to be used to improve its products. [Gemini pricing](https://aistudio.google.com/docs/pricing) · [Groq rate limits](https://console.groq.com/docs/rate-limits) · [Groq structured outputs](https://console.groq.com/docs/structured-outputs)

```powershell
.\.venv\Scripts\python.exe -m unittest discover -s tests -v
.\.venv\Scripts\python.exe -m uvicorn main:app --host 127.0.0.1 --port 8765 --no-access-log
```

In a second PowerShell terminal:

```powershell
Invoke-RestMethod http://127.0.0.1:8765/health
$backendCredential = Read-Host 'Backend access token'
$headers = @{ Authorization = "Bearer $backendCredential"; "X-Sahulat-Conversation" = "2" }
Invoke-RestMethod http://127.0.0.1:8765/health -Headers $headers
$request = @{
    request_id = [guid]::NewGuid().ToString()
    session_id = [guid]::NewGuid().ToString()
    screen_version = 1
    language = 'en-US'
    query = 'What might happen if I lower my offer?'
    context = @{
        screen = 'HOME'; phase = 'SET_ROUTE'; goal = 'BOOK'; mode = 'TEACH'
        controls = @('DESTINATION'); focused = $null; rides = @()
        current_fare = $null; payment = $null; auto_accept = $null
    }
    memory = @{
        budget_pkr = $null; vehicle = 'ANY'; ac_required = $false
        recent_rides = @(); recent_control = $null; clarification = 'NONE'
    }
} | ConvertTo-Json -Depth 5
Invoke-RestMethod http://127.0.0.1:8765/assist -Headers $headers -ContentType 'application/json' -Method Post -Body $request
Remove-Variable backendCredential,headers
```

Authenticated health reports configured models eligible to try or in cooldown. Its `cooldowns` field shows the reason and seconds remaining. An entry named `*` applies to the whole provider. Failed grounding, invalid structured replies, and timeouts cut short by the overall request deadline trigger fallback for that question without cooling the model for other users. Check the Render service logs for the request ID and its provider outcomes. A successful request and its model in the backend log establish account access. An unconfigured service returns the structured offline outcome.

## Connect the Android debug app

From the project root, with the phone connected and authorized:

```powershell
.\run.ps1
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb reverse tcp:8765 tcp:8765
.\provision-online.ps1 -BackendUrl http://127.0.0.1:8765
.\logs.ps1
```

When multiple devices are listed, add `-s DEVICE_SERIAL` before `reverse`. For an emulator, use `http://10.0.2.2:8765` or set up ADB reverse for that emulator separately.

In Sahulat, open **Online help** and choose **Yes, use online help** or **No, stay offline**. Then open inDrive and ask with the floating assistant. To verify continuity, ask for a ride within your budget on Home, enter the route manually, and stop at the fare preview. The phone reuses your preferences locally at each step.

## Routing and later deployment

Requests use a 13-second overall provider deadline and a four-second attempt limit by default. Provider or project failures open a provider circuit when identified. Other failures cool down the affected model, honor `Retry-After`, and advance the chain. A safety refusal ends the request. One bounded transport retry is available. The tests simulate both providers and exercise all fallback levels, request validation, cancellation, cooldowns and privacy filtering.

The development server uses a loopback bind, bearer authentication, a request body limit and process-local limits (20 requests per minute and four simultaneous requests). For hosted use, configure an HTTPS endpoint with per-user authentication, expiring credentials, per-user and shared rate limits, and cost controls. Keep provider credentials server-side. The Android app requires HTTPS outside its debug loopback configuration.

### Host a private demo on Render

Push the source files to your Git repository. Keep `.env` on your laptop. In Render, create a Python **Web Service** from the repository and use these settings:

| Setting | Value |
| --- | --- |
| Root directory | `backend` |
| Build command | `pip install -r requirements.txt` |
| Start command | `uvicorn main:app --host 0.0.0.0 --port $PORT --no-access-log` |
| Health check path | `/health` |

Add `GEMINI_API_KEY`, `GEMINI_MODELS`, `GROQ_API_KEY`, `GROQ_MODELS`, and `SAHULAT_BACKEND_TOKEN` in Render’s **Environment** settings. The person setting up a demo phone installs the debug app with `.\run.ps1` and runs `.\provision-online.ps1` from the project root. The provisioning script reads the hosted service's matching token from the developer’s ignored `backend/.env`, validates it, and writes it to app-private storage. It defaults to `https://sahulat-1ddh.onrender.com`. Pass `-BackendUrl` to use another deployment. The person using the phone only sees the Yes or No choice. Public distribution requires a production enrollment mechanism with individual credentials. For a free instance, visit `/health` and wait for an OK response before a demo. [Render deployment settings](https://render.com/docs/your-first-deploy) · [Render free instance limits](https://render.com/docs/free)

The default provider order is now `groq,gemini`. On Render, set `GROQ_MODELS=openai/gpt-oss-20b,openai/gpt-oss-120b` to try the faster Groq model first, and `GEMINI_MODELS=gemini-3.5-flash-lite,gemini-3.8-flash,gemini-3.6-flash` for the tested fallback list. Set `SAHULAT_PROVIDER_ORDER` to override the provider order. These defaults are based on a small synthetic budget and follow-up comparison, so check provider outcomes again on live traffic before changing timeouts.

For budget lists, the backend interprets intent and checks optional references. Sahulat performs the arithmetic against the observed fare rows. It highlights only current selectable bounds. The Android pilot interprets bare amounts as PKR when a known fare node has no explicit currency anywhere on that screen. It keeps speech and text local when the private-detail check blocks online sharing.

The Android client keeps trip context in memory for the current guidance session. Conversation version 3 shares up to six structured turns with the scoped screen context and ride preferences. The same request goes to each fallback model. The history payload omits earlier transcripts, locally recorded destination names, route addresses and view bounds. The phone resolves visual targets, calculates fare differences from the current screen and keeps hypothetical changes separate from saved preferences. Ending guidance clears the trip state.

### Enable online help for fresh installs

Deploy this backend update, then add `SAHULAT_PUBLIC_HELP=true` in Render’s **Environment** settings. A fresh app install uses Sahulat’s hosted guest endpoint after the user chooses **Yes, use online help**. It requires neither a code nor ADB provisioning. The original private route remains available to configured developer devices.

Guest access is a limited demo mode. The per-source limit over ten minutes is eight AI questions for contextual requests and four for older clients. The service still allows 40 guest AI questions per process per 24 hours. Existing concurrency and request limits also apply. The in-memory limits reset when the service restarts. Configure provider-side quotas or spending controls before enabling guest help. For general public distribution, use shared quotas that survive restarts and per-install attestation or individual authentication.
