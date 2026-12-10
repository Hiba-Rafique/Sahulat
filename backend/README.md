# Sahulat online assistance

Sahulat handles known guidance locally. With online assistance enabled, the user can review and send an unfamiliar question to this FastAPI service. The service asks Gemini first and Groq second for a structured interpretation. Android resolves live targets, checks prices and constraints, and renders the answer in English or Urdu.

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
$headers = @{ Authorization = "Bearer $backendCredential" }
Invoke-RestMethod http://127.0.0.1:8765/health -Headers $headers
$request = @{
    request_id = [guid]::NewGuid().ToString()
    session_id = [guid]::NewGuid().ToString()
    screen_version = 1
    language = 'en-US'
    query = 'I have 400 rupees and need an AC car'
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

Authenticated health reports configured models eligible to try or in cooldown. Eligibility is inferred from configuration and recent failures. A successful request and its model in the backend log establish account access. An unconfigured service returns the structured offline outcome.

## Connect the Android debug app

From the project root, with the phone connected and authorized:

```powershell
.\run.ps1
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb reverse tcp:8765 tcp:8765
.\logs.ps1
```

When multiple devices are listed, add `-s DEVICE_SERIAL` before `reverse`. For an emulator, use `http://10.0.2.2:8765` or set up ADB reverse for that emulator separately.

In Sahulat, open **Online assistance** on the dashboard or from the overlay’s **More** menu. Enable it, enter `http://127.0.0.1:8765` and the backend access token, then save. Open inDrive, use the floating assistant’s microphone or **Type a question**, and approve the exact wording for an online request. To verify continuity, try a budget-and-AC request on Home, enter a route manually, and stop at the fare preview. Compare guidance against the visible fares. The phone reuses preferences locally at each step.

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

Add `GEMINI_API_KEY`, `GEMINI_MODELS`, `GROQ_API_KEY`, `GROQ_MODELS`, and `SAHULAT_BACKEND_TOKEN` in Render’s **Environment** settings. Use a separate random backend token for the hosted service. Enter the HTTPS Render URL and that token in Sahulat. Use the free instance for a demo if you are comfortable waiting for it to wake after idle time. Visit `/health` and wait for an OK response before opening Sahulat. [Render deployment settings](https://render.com/docs/your-first-deploy) · [Render free instance limits](https://render.com/docs/free)
