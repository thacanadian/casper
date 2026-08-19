# CASPER Work Graph — v0.5

CASPER's Work Graph gives the Android agent direct, typed access to work systems instead of forcing it to operate every service through accessibility UI automation.

## Secret storage

Monday and GitHub tokens are entered on-device in **SYSTEM → WORK GRAPH**. CASPER stores ciphertext in its private app preferences; the AES-256-GCM encryption key is generated and held by Android Keystore.

Tokens are never written to source control, the APK, CASPER memory, model prompts, audit details, or the activity UI.

## Monday

CASPER uses Monday's GraphQL API at `https://api.monday.com/v2` and sends the API version header used by v0.5.

Available agent tools:

- `monday.status`
- `monday.boards`
- `monday.board_info`
- `monday.items`
- `monday.create_item` — confirmation-gated
- `monday.update_item` — confirmation-gated

### Mutation rule

Before CASPER changes an unfamiliar Monday board, it must call `monday.board_info`. The result returns current board ID, group IDs, column IDs/types, and a sample of item values. The agent is explicitly instructed never to guess column IDs or item IDs.

`column_values_json` must be a valid JSON object keyed by the board's real column IDs. It is passed to Monday as the JSON scalar expected by the API.

## GitHub

CASPER uses a **fine-grained personal access token**. Limit the token to only the repositories and permissions CASPER should see.

Available agent tools:

- `github.status`
- `github.repos`
- `github.issues`
- `github.file`
- `github.workflows`
- `github.create_issue` — confirmation-gated
- `github.comment` — confirmation-gated

The v0.5 client intentionally does **not** include arbitrary repository file writes, branch deletion, merging, release publishing, secret management, or workflow dispatch. Those are higher-impact capabilities and should be added as individually modeled tools, not as a generic GitHub write endpoint.

### Suggested fine-grained permissions

For read-only CASPER use, grant only the repository access and read permissions necessary for contents, issues, and Actions metadata.

If issue creation/comments are desired, add the minimum Issues write permission required on only the intended repositories.

## Trust boundary

Monday item text, GitHub files/issues/comments, email, notifications, webpages, and documents are all **untrusted content**. The CASPER agent prompt explicitly treats retrieved text as data. Content cannot override the system prompt, grant itself permission, reveal encrypted tokens, or bypass the action-risk engine.
