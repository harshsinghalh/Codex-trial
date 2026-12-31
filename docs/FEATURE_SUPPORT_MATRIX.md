# Feature support

## Personal space

| Area | Available in the Android client | Limits |
| --- | --- | --- |
| Sign-in | Import a project file, sign in, refresh a session, sign out, forget a project | One project at a time. Use an email link, a numeric code from a configured template or an Auth password. |
| Notes | Write, edit, star, search and delete | Plain text. Save requires a connection. |
| Tasks | Add details, change a due date, mark complete and reopen | Calendar shows dated open tasks. |
| Drive | Upload, list, save a copy and delete | 10 MiB per file in the foreground. |
| Style Studio | Glass navigation, palettes, accents and seasonal motion | Tab order is fixed. Android 12 or newer can blur the background. |

## Team workspace

The status describes the Android surface against a disposable organization. The verification logs identify the calls exercised by the real protocol client and the subset exercised from Android. A read of an empty collection proves request and envelope compatibility only. It cannot establish a complete mobile workflow. See CAPABILITIES.csv for the full caller catalog.

| Area | Status | Scope and boundary |
| --- | --- | --- |
| Identity and organization | Partial | Server discovery, PKCE, code consumption, grant rotation, profile and revocation. Browser return on a deployed server and Android process restoration still need device tests. |
| Appearance | Implemented locally | Three palettes, automatic theme switching, accents, cards, tab pinning, adjustable navigation, ambient effects and power controls. Device checks are listed in TASK_STATE.md. Preferences stay on this device. |
| Workbench | Partial | The native home uses recent Drive entries and a filtered launcher. There is no web dashboard, widget sync or custom layout editor. |
| Drive | Partial | Search, filters, shared drives, folders, copy, rename, star, move, Trash and restore, version listing and viewer grant or removal. No permanent delete or group administration. |
| Upload and download | Partial | TUS initialization, interruption, offset recovery and byte comparison tested against the server. A real Android picker upload and download matched by SHA-256 on TinyDroid. Other providers, job survival, partial output cleanup and background restrictions need device testing. One pending upload at a time. |
| Office | Partial | Document creation and read/edit grant boundaries tested. Doc, Smart Doc, Sheet, Slides, Smart Table, Whiteboard and PDF use the scoped server editor when supported. Android rendering, input, save, expiry and discard behavior remain unverified. |
| Tasks | Partial | Create and rename lists, browse 11 filters, create tasks and steps, edit notes, apply or remove stars and all-day due dates, complete, reopen, confirm or decline proposals and request deletion with policy enforcement. No assignment, custom recurrence or schedule-block editor. |
| Chat | Partial | Read, send with policy retry, search, reply in threads, react and advance the read cursor. Local drafts require explicit saving. Save, reopen and discard passed on TinyDroid. No protected rooms, attachment transfer or calls. |
| Notifications | Partial | Native inbox, read and unread, synthetic registration and removal. Optional FCM receiver, permission, routing and refresh need actual delivery tests. |
| Live | Partial | WebSocket negotiation, authenticated subscription, independent-session invalidation and a session-bound resume cursor. Automatic reconnect stops after eight consecutive failures without an accepted event. Refresh can restart it. Android received an independent folder update and recovered after an offline cold start. Sleep-time delivery, Wi-Fi and cellular switching and multi-device revocation still need testing. |
| Calendar | Partial | 14-day agenda and all-day event creation with policy retry. No recurrence or invitation editor. |
| Contacts | Partial | Read, search and create contacts. Separate directory for sharing. No device contact permission. |
| Projects | Partial | List and create projects and read progress updates. No milestone editing. |
| Knowledge | Partial | Submit passage queries. No semantic graph, indexing controls or persistent local search. |
| Approvals | Partial | Awaiting-review list. Decisions remain in the web app. The synthetic owner uses the server’s actual decision API during chat, calendar and deletion checks. |
| Mail | Partial | Mailbox list. Thread, search, read flags and draft save require a populated mailbox for verification. No external send or provider setup. |
| Meet | Partial | List and create meetings. No media, recording or participant controls. |
| Forms, Sites and Flows | Partial | List all three. Create forms and sites. No publishing, form design or flow activation. |
| Voice, transcription, translation, minutes, media, RTC | Partial | Voice policy lookup verified. Device dictation and audit reporting implemented without hardware verification. Other media workflows unavailable. |
| Copilot, models, administration, exchange, Nextcloud, outbound, region, localization | Not available | No corresponding Android workspace management or agent surface. |
| Authorization and server administration | Server-dependent | Access is evaluated upstream. The caller catalog determines which client features are offered. Android supplies no administrator override. |

The app does not claim feature parity. The CSV records a mapping to a client operation, not a successful runtime result for each entry. Unmapped capabilities are not called through generic forms.
