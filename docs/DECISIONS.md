# Decisions and trade-offs

1. Use dynamic registration and a per-variant callback. This supports installations without shipping an OAuth secret. A verified HTTPS return remains preferable for public distribution once the owner supplies a domain and certificate association.
2. Keep only one workspace active. This reduces the chance of a document grant or resumable transfer crossing accounts. Switching removes the previous local session.
3. Show current authorized responses without a local document database. This avoids retaining private content after revocation but limits offline use. A transport failure leaves the visible page in memory. Explicit permission failures clear protected rows.
4. Use the server editor for formats with a supported embed entry. A second mobile document model would require a separate compatibility and conflict-resolution implementation. Rendering and confirmed saves still need full HTTPS deployment testing.
5. Use material surfaces and native paths with a reduced-motion option. The references informed the visual language. Blur and refraction are not required for legibility on older devices.
6. Treat a lost refresh response as an uncertain rotation. Keep the old grant only for narrowly identified failures before transmission. Reauthentication is safer than repeatedly replaying a potentially consumed refresh token.
7. Keep the recovered bytecode and new Kotlin implementation separate. The Kotlin build has its own version code, commit and signing certificate. It cannot be used to reproduce the old APK byte for byte.
