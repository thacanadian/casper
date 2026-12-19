# CASPER Cloud

CASPER can organize tasks on Vercel without a model. For open-ended questions, the same function can call a private, locally installed Ollama model on a reachable computer. Vercel does not host the model weights. The Android ChatGPT and direct Ollama providers remain separate choices.

## Deploy

1. Import `thacanadian/casper` into your personal Vercel Hobby workspace. The repository root and `backend` are both supported project roots. Choose framework **Other**, Node **24.x**, and production branch `main`. Keep Git-connected production and preview deployments enabled. The checked-in build runs the type checker and tests before deployment.
2. Open the deployment's **production** origin followed by `/api/status`. Expect JSON containing `"service":"casper"`, `"version":1` and `"status":"ok"`. Status is public and contains no device or model information.
3. On the S24, open **Connections → More Setup → CASPER Cloud (Vercel)**. The default production origin is `https://casper-theta-rosy.vercel.app`. Verify the origin and tap **Save and show enrollment hash**. Only the phone holds the bearer credential. It is generated separately for each origin and stored using the existing Android Keystore vault.
4. Add the displayed hash as the Vercel **Production** environment variable `CASPER_DEVICE_SHA256`. Redeploy. Keep production values out of Preview. For preview integration tests, enroll an independent device credential against that preview origin and use separately scoped values. Anyone running a trusted preview with real upstream credentials can access that upstream.
5. Disable **Local-only mode**, tap **Check cloud status**, then try the example below. A successful plan proves device authentication. The status check alone proves reachability. Turn Local-only back on for offline operation.

## Use

Try `plan: @send Send report 2 min after @edit; @edit Edit report 8 min`. CASPER previews the text and destination. Say or type **send to cloud** within two minutes to receive the ordered checklist and 10-minute estimate. **Cancel**, an intervening turn, changing providers or restarting discards the draft. Simple steps can be separated by newlines, semicolons or “then”. Use one optional labeled prerequisite per step. Cycles, duplicates and unknown prerequisites return a validation error.

Other chat text that reaches the Vercel provider is an explicit reasoning request. The app sends only the approved text and mode. The backend returns text and has no phone tools. A timeout, offline network, rejected enrollment or unavailable model ends the request. Choose On-device or enable Local-only for offline chat. Existing local phone commands and their approval rules stay on the device.

## Optional model

On a computer you control, run Ollama with an installed local model and cloud features disabled (`OLLAMA_NO_CLOUD=1`). Vercel must be able to reach a private gateway over HTTPS that enforces a bearer token. Expose only the required `POST /api/show` and `POST /api/chat` routes through that gateway. A phone-local address, unauthenticated public Ollama port or tunnel requiring an interactive login will not work. The computer must be awake. Configure the following **Production** variables, then redeploy.

| Variable | Value |
| --- | --- |
| `CASPER_OLLAMA_ORIGIN` | Exact HTTPS origin of your protected gateway, without a trailing slash |
| `CASPER_OLLAMA_MODEL` | Name of the installed local model |
| `CASPER_OLLAMA_TOKEN` | Gateway bearer secret, stored as a sensitive Vercel variable |

The server checks model metadata before sending any prompt and declines cloud models or redirects. The gateway must be under your control and enforce local inference. Planning works with the model variables absent. This implementation has no metered model API, ChatGPT subscription proxy, paid fallback or database. A self-hosted model uses the host's electricity and network. Vercel usage is subject to the account's plan limits.

## API and limits

- `GET /api/status` checks the service version.
- `POST /api/assist` accepts the device bearer and exactly `{"consent":true,"mode":"plan","text":"one; two"}`. The other mode is `reason`. Up to 4,000 characters and 16 KiB of encoded JSON are accepted. The client never supplies a model, URL, tools, memory or history.
- The shared deadline for reading the request and contacting Ollama is 20 seconds. The Vercel function limit is 30 seconds. Replies use `Cache-Control: no-store`. Application code does not log prompts, tokens or answers. Platform access logs can include route and request metadata.
- Each warm function instance admits 12 authenticated attempts per minute across its concurrent requests. Excess requests receive HTTP 429 with `Retry-After`. Cold starts and scale-out reset or multiply this allowance. For a hard fleet-wide cap, enforce a shared quota on the private gateway before enabling inference.
- Clear or replace the enrollment hash and redeploy to revoke the device on the new deployment. Remove access to prior deployments containing revoked credentials and rotate the upstream gateway token if needed.

Run `npm ci && npm run build` in this directory with Node 24. Run `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` at the repo root with the Android SDK and Gradle 9.5.0. The Android workflow also verifies the APK signature.
