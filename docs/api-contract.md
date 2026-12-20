# API contract: Android client and eXocortex backend

Contract version: **1 (draft)**. Issue: #8.

This document says which backend API the Android app uses, which data it expects, and which security rules apply. It contains no server address, no account and no user data. Example data lives in [mock fixtures](#mock-fixtures).

Summary:

- The app uses the existing REST API for conversations, messages, runs, attachments and cancellation. Nothing new is needed there.
- Two backend gaps block a real connection: login for a native app ([exocortex#434](https://github.com/HannaPanda/exocortex/issues/434)) and run streaming for token clients ([exocortex#435](https://github.com/HannaPanda/exocortex/issues/435)).
- Until #435 exists, the app polls the run. This works today, because the run carries the answer text so far.

## 1. Scope

In scope for contract version 1:

1. Sign in, refresh, sign out, revoke.
2. Pick a workspace.
3. Create a conversation and send a message, with optional attachments.
4. Follow a run until it ends, and cancel it.
5. Error handling.

Out of scope for version 1: page editing, search, voice transcription, push notifications and device actions. Each needs its own contract section before the app uses it.

## 2. Transport

| Rule | Value |
| --- | --- |
| Base URL | Set by the user at sign-in. Never built into the APK. |
| Protocol | HTTPS only. The app blocks cleartext traffic. |
| Format | JSON, UTF-8. Uploads use `multipart/form-data`. |
| Authentication | `Authorization: Bearer <access token>` on every request. No cookies. |
| Client identity | `User-Agent: eXocortex-Android/<versionName>` |
| Correlation | The server returns `x-correlation-id`. The app shows it in error details so a bug report can name it. |
| IDs | Opaque strings, 8 to 64 characters, one path segment. The app never parses them. |
| Timestamps | ISO 8601 strings in UTC. |

### Compatibility rules

1. The app ignores fields it does not know.
2. An unknown enum value maps to an "unknown" state. It never crashes the app.
3. The server may add fields and endpoints in any release.
4. Removing or renaming a field, or changing its meaning, is a breaking change. It needs a new contract version and a coordinated app release.
5. Optional capabilities are detected by trying them. Example: if the SSE endpoint answers `404`, the app polls.

## 3. Authentication

### Target: OAuth 2.1 with PKCE (backend #434)

1. The user enters the server URL in the app.
2. The app opens the authorization page in a Custom Tab (system browser). The app never sees the password.
3. The redirect returns to the app through a verified App Link. A custom scheme is only a fallback, because other apps can claim it. PKCE protects the code in both cases.
4. The app exchanges the code for a short-lived access token and a rotating refresh token.
5. The tokens are valid for the REST API and for run streaming. Scope: read conversations, write messages, cancel own runs.
6. Each device appears as its own entry in the account. The user can revoke it in the web app.

### Interim: personal API token (debug builds only)

Until #434 is done, a debug build may accept a personal `exo_` API token that the user creates in the web app. Rules:

- Scopes `read` and `write` only. Never `admin`.
- Only in debug builds. Release builds offer only OAuth.
- Same storage rules as OAuth tokens ([section 8, T3](#t3-credential-storage)).

### Token lifecycle

| Event | App behavior |
| --- | --- |
| `401 unauthenticated`, `401 api_token_expired` | Refresh once. If that fails, show the sign-in screen. |
| `401 api_token_invalid` | Token was revoked. Delete local tokens and local data. Show the sign-in screen. |
| `403 api_token_insufficient_scope`, `403 forbidden` | Show "not allowed". Do not retry. |
| User signs out | Call the revoke endpoint from #434, then delete tokens and local data, also when the call fails. |
| Refresh token used twice | The server treats this as theft and revokes the device (rotation rule from #434). |

### Per-user isolation

- The server checks every request against the token's user. A conversation, attachment or run of another user answers `404` or `403`.
- The app holds one account per installation. Signing out deletes all local data of that account.
- An attachment belongs to its conversation. Only the conversation owner can read it.

## 4. Endpoints

All paths are relative to the base URL.

| Step | Method and path | Request | Response | Fixture |
| --- | --- | --- | --- | --- |
| List workspaces | `GET /api/workspaces` | none | `{ workspaces: Workspace[] }` | `workspaces.list.response.json` |
| Create conversation | `POST /api/ai/conversations` | `{ workspaceId, documentId: null, pageContextEnabled: false }` | `{ conversation }` | `conversation.create.*.json` |
| Upload attachment | `POST /api/ai/conversations/{conversationId}/attachments` | multipart, one file part | `{ attachment }` | `attachment.upload.response.json` |
| Send message | `POST /api/ai/conversations/{conversationId}/messages` | `{ content, attachmentIds? }` | `{ run, command, userMessage }` | `message.post.*.json` |
| Read run | `GET /api/ai/runs/{runId}` | none | `AiRun` | `run.*.json` |
| Cancel run | `POST /api/ai/runs/{runId}/cancel` | none | `AiRun` | `run.cancelled.json` |
| Run events (proposed) | `GET /api/ai/runs/{runId}/events` | `Last-Event-ID` header | SSE stream | `run.events.proposed.sse` |

Notes on the send step:

- `content` is at most 20 000 characters. It may be empty only if `attachmentIds` is not empty.
- Exactly one of `run` and `command` is set. `command` is the answer to a chat command such as `/clear`. The app shows its result and starts no run tracking.
- `409 ai_conversation_locked`: a run is already active in this conversation. The app shows the active run instead of sending again.

## 5. Session identity

| Term | Meaning |
| --- | --- |
| Assistant session | One opening of the panel, for example by the side button. |
| Conversation | Server object that holds the messages. |
| Run | One answer of the assistant to one message. |

Proposed default for slices #2 and #3:

1. A new assistant session continues the last conversation if its last message is less than 10 minutes old.
2. Otherwise the app creates a new conversation in the default workspace.
3. The user can always start a new conversation from the panel.
4. Closing the panel does not cancel a running run. The answer is visible on the next opening. Only the stop button cancels.

## 6. Following a run

### Run status

`pending`, `running` and the terminal statuses `completed`, `failed`, `cancelled`, `timed_out`.

### Version 1: polling (works today)

1. After sending, the app reads `GET /api/ai/runs/{runId}` every 7 seconds while the panel is visible.
2. `resultText` is the answer so far. It is authoritative also while the run is still running. The app replaces the shown text with it.
3. The app stops polling at a terminal status, or when the panel closes.
4. On `failed` or `timed_out`, the app maps `errorCode` to a message. `errorDetail` is developer-facing and is not shown as the main message.

### Version 2: streaming (after backend #435)

1. The app opens `GET /api/ai/runs/{runId}/events` with the bearer token.
2. Events have the same payloads as the existing `ai.run.*` events: `ai.run.phase`, `ai.run.progress`, `ai.run.completed`, `ai.run.failed`.
3. `ai.run.progress` carries `delta` and `sequence`. Sequences start at 1 and increase by 1.
4. After a disconnect, the app reconnects with `Last-Event-ID` set to the last sequence.
5. If a sequence is missing, the app stops appending deltas and reloads `resultText` from the run.
6. If the stream is silent for 30 seconds, the app falls back to polling.

### Cancellation

- `POST /api/ai/runs/{runId}/cancel` returns the run with status `cancelled`.
- A run that already ended answers `409 conflict`. The app then reads the run once and shows its final state.
- The app shows the partial `resultText` of a cancelled run, marked as stopped.

## 7. Errors

Every error response has this body and the `x-correlation-id` header:

```json
{ "code": "payload_too_large", "message": "File exceeds the upload limit", "correlationId": "…", "details": {} }
```

- The app decides by `code`. `message` is developer-facing English and never shown as the main text.
- `details` is optional and has no fixed shape. The app does not depend on it.
- An unknown `code` is handled by its HTTP status class.

| Code | Status | App behavior |
| --- | --- | --- |
| `validation_failed` | 400 | Bug in the app. Show a generic error with the correlation ID. |
| `unauthenticated`, `api_token_expired`, `api_token_invalid` | 401 | See [token lifecycle](#token-lifecycle). |
| `forbidden`, `api_token_insufficient_scope` | 403 | Show "not allowed". |
| `not_found` | 404 | Conversation or run is gone. Start a new conversation. |
| `ai_conversation_locked`, `ai_conversation_compacting` | 409 | Wait for the active run, then allow sending again. |
| `conflict` on cancel | 409 | The run already ended. Read it once and show its final state. |
| `payload_too_large` | 413 | Show the limit. Do not retry. |
| `unsupported_media_type`, `ai_chat_attachment_invalid` | 415, 409 | Show "file type not supported". |
| `ai_chat_attachments_limit` | 422 | Show "too many attachments". |
| `rate_limited` | 429 | Retry after a delay. Honor `Retry-After` if present. |
| `ai_provider_unavailable`, `ai_tools_unavailable` | 503 | Show "assistant unavailable". The user may retry. |
| `internal_error` | 500 | Show a generic error with the correlation ID. |

Retry rules:

1. The app retries only `GET` requests and `POST …/cancel` on its own, with exponential backoff, at most 3 times.
2. The app never retries `POST …/messages` on its own. A repeated send can create a second run. The user decides.

## 8. Attachment limits

| Limit | Value |
| --- | --- |
| File size | Server setting. Default 25 MiB (26 214 400 bytes). The app checks against 25 MiB first and still handles `413`. |
| Files per message | At most 20. The workspace may allow fewer images per run. |
| Images | PNG, JPEG, WebP, GIF, AVIF. No SVG. |
| Documents | PDF, Office formats, OpenDocument, plain text, Markdown, CSV, JSON. |

Flow:

1. Upload each file to the conversation. The answer contains its `attachment.id`.
2. Send the message with `attachmentIds` in the order the user added the files.
3. An uploaded but unsent attachment stays in the conversation. It is deleted with the conversation.

The server checks the file bytes, not only the declared type. The app sends the real MIME type and the original file name.

## 9. Threat model

### Assets

1. Access token and refresh token.
2. Conversation content and attachments.
3. Screen content of other apps, if the user shares it.
4. The device itself: lock screen, other apps, future device actions.

### Trust boundaries

| Boundary | Untrusted side |
| --- | --- |
| Other app → assistant | Screen text, screenshots and shared content |
| Backend → app | Every response body, including model output |
| Lock screen → panel | Whoever holds the locked device |
| Other apps on the device → app components | Every intent and binding not from the system |

### T1: Untrusted screen content

Risk: text on the screen of another app contains instructions for the model (prompt injection), or private data leaves the device without intent.

Rules:

1. The app sends screen content or a screenshot only after an explicit user action per message. Never automatically.
2. The app shows what it will send before sending.
3. Android withholds content of secure windows (`FLAG_SECURE`). The app does not try to get around this.
4. Screen content is sent as an attachment, not as part of the user's own text. The backend then treats it as foreign content and fences it in the prompt.
5. On the lock screen, the app sends no screen content.

Spike #1 result: the tested device delivers no screen content to the session by default. This threat becomes active once a feature requests it.

### T2: Malicious or compromised server responses

Risk: a hostile server or a manipulated model answer tries to run code, open links, start intents or exhaust the device.

Rules:

1. The app renders answers as text with a safe Markdown subset. No HTML, no WebView with JavaScript.
2. Links open only after a tap and a visible target. Only `https` links. The app drops `javascript:`, `intent:`, `file:`, `content:` and other schemes.
3. The app loads no remote images in answers. No tracking pixels.
4. Server content never starts an intent, a device action or a setting change.
5. The app limits response sizes. Answer text above 1 MB is cut and marked.
6. JSON parsing is strict on types and lenient on unknown fields.

Test fixture: `hostile.run.completed.json` contains script tags, dangerous links, a remote image and an injection sentence. It must render as inert text.

### T3: Credential storage

Risk: tokens leak through backup, logs, other apps or a stolen device.

Rules:

1. Tokens are stored encrypted in app-private storage. The key is an AES-GCM key in Android Keystore, not exportable.
2. The key requires an unlocked device (`setUnlockedDeviceRequired`). A locked device cannot read the tokens.
3. Backup and device transfer exclude all app data (`data_extraction_rules.xml`, already active).
4. Tokens never appear in logs, crash reports, screenshots or notifications. The evidence log records metadata only.
5. Sign-out and server-side revocation delete local tokens and local data.
6. Release builds trust only system certificate authorities. Debug builds may also trust user-installed certificates for local tests.

### T4: Device actions

Contract version 1 has no device actions. Before any device action exists (for example opening an app, setting an alarm, calling), these rules apply:

1. Each action type is on an allowlist in the app. The server cannot add types.
2. Each action needs an explicit confirmation on the device, with a readable summary.
3. No action while the device is locked.
4. No action triggered by screen content or attachment content alone.

### T5: Lock screen

Spike #1 shows that the panel opens over the lock screen. Rule: fail closed.

1. While locked, the panel shows no history and no answers.
2. While locked, the panel sends nothing. It offers only "unlock to continue".
3. After unlock, the panel resets its state and loads it fresh.

### T6: Other apps on the device

1. The voice interaction components require the system permission `BIND_VOICE_INTERACTION`.
2. The recognition service stub is exported like every recognition service. It returns an error and holds no data. It must be reviewed before it does real recognition.
3. The app has no content provider and no exported component that returns data.
4. The OAuth redirect uses a verified App Link and PKCE, so another app cannot use a stolen code.

### Residual risks

- A compromised backend sees all conversation content. The app cannot protect against its own server.
- A device with root access or malware with accessibility rights can read the screen. This is outside the app's control.

## 10. Backend gaps

| Gap | Backend issue | Blocks |
| --- | --- | --- |
| Login for a native app, tokens valid for REST and streaming, per-device revocation | [exocortex#434](https://github.com/HannaPanda/exocortex/issues/434) | Release builds with a real backend |
| Run event stream for token clients | [exocortex#435](https://github.com/HannaPanda/exocortex/issues/435) | Live streaming. Polling works without it. |

Possible later additions, not blocking: an idempotency key for sending messages, and a capability endpoint for clients.

## Mock fixtures

Location: [`app/src/test/resources/contract/v1/`](../app/src/test/resources/contract/v1/). All IDs, names and texts are invented. Unit tests and the mock transport in slices #2 and #3 use them.

| File | Content |
| --- | --- |
| `workspaces.list.response.json` | One workspace |
| `conversation.create.request.json`, `conversation.create.response.json` | New empty conversation |
| `attachment.upload.response.json` | Uploaded PNG |
| `message.post.request.json`, `message.post.response.json` | Message and pending run |
| `run.running.json`, `run.completed.json`, `run.failed.json`, `run.cancelled.json` | Run in each state |
| `run.events.proposed.sse` | Proposed event stream from #435 |
| `error.*.json` | Error bodies for the main error codes |
| `hostile.run.completed.json` | Hostile answer for T2 tests |
