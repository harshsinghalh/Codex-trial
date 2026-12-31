# Upstream audit

The reference is [dream-num/openworkspace](https://github.com/dream-num/openworkspace/tree/50b76838c1d1cf04a212cc8656beb96a754cdb9a). The checkout came from the codeload archive at that commit. Its SHA-256 was 045ac75a1dd01bf21dd8ab00fdb512350abe9a2538d833ab4eeda4e17b555527. The Android repository stands alone. No server patch or additional authorization service is required.

The audit covered repository guidance, server composition, the client and interface design, accounts, permission checks and the embedded editor. Relevant entry points include AGENTS.md, docs/architecture.md, docs/design/clients.md, docs/design/interface.md, docs/guides/accounts.md, docs/guides/embedding.md, apps/api/src/testing.ts, apps/api/src/embedding-app.test.ts, apps/api/src/uploads.test.ts, apps/api/src/notifications.test.ts, apps/api/src/live.ts and platform/server-core/src/events/live.ts. Node 24.24.0 and pnpm 12.29.0 were used with the pinned workspace lockfile and server module selection.

## Contract boundaries

| Interface | Behavior |
| --- | --- |
| Health and discovery | Check live and ready before requesting authorization metadata. Require the same issuer, same-origin OAuth endpoints and S256. |
| Identity | Register a public app, launch the browser, consume a state-bound response with issuer and code, exchange with the original verifier, rotate a single refresh grant and request revocation at removal. |
| Catalog | Query the authorized caller’s /workspace-api/capabilities?ids=… endpoint. Op.kt maps 65 HTTP operations. The app requests groups of at most 28 identifiers and checks version, channel and availability against each response. See CAPABILITIES.csv for every pinned version. |
| Dispatch | POST JSON to /workspace-api/capabilities/{id}. Missing, disabled or mismatched operations remain unavailable. The server controls authorization. |
| Drive | Search, read access grants, create folders and Office documents, grant a person viewer access. Upload initiation returns a relative TUS path. HEAD determines the current byte offset. A completed response must match the file ID. Download only raw bytes. |
| Office | Ask identity.embed.session.create for a file, validate audience and expiry, then open /embed/editor?host=app. Only open-workspace.embed.v1 messages cross the scoped bridge. |
| Live | /workspace-api/live negotiates open-workspace.live.v1 with bearer authentication. A wildcard subscription receives permitted events. Resume uses the last event identifier. A reset invalidates that cursor. |
| Notifications | The API can register an FCM device and unregister a returned ID. The provider serializes JSON in the ow field. Background Android alerts can include provider-rendered content. Delivery requires a configured provider and device. The native inbox reads the server directly. |

The owner fixture exposed 1,705 catalog entries. The capability inventory CSV records the caller’s view and client coverage, including the unsupported entries. It is not a claim about every installation. Recheck contracts and roles on every upgrade.

## Design sources

The uploaded Android Liquid Glass UI, Liquid Glass Design Spec and Sakuga VFX references informed the gradient layers, bright pressed surfaces, spring choices, typography and reduced effects. The implementation uses native Compose drawing and theme tokens. It does not load a gallery or include a browser copy of the design samples. App assets include DM Serif Display, Plus Jakarta Sans, JetBrains Mono and Doto with notices. Some fonts are reserved for later screen work. No GPU-specific refraction renderer is required.
