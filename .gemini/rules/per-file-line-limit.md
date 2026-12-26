# Per-File Line-Limit Rule (LocalReel)

Keep Kotlin source files cohesive, readable, and fast for ART/R8 and Compose recomposition scopes:

- **Target:** `<= 350` lines per `.kt` file.
- **Hard cap:** `<= 400` lines for all new or substantially edited `.kt` files.
- **When a file approaches 380+ lines:** extract cohesive same-package helpers, UI sections, or factory/state modules (e.g. `*Helpers.kt`, `*Controls.kt`, `*Factory.kt`, `*Page.kt`) rather than growing a monolith.
- **No `!!` non-null assertions** in new or modified production code.
- **Preserve core LocalReel architecture:** NextLib + 3-player `ExoPlayer` pool, bit-transparent flat DSP bypass, strict Private Vault isolation (never expose `.lrv` over LAN Cast/HTTP, Share, Bookmarks, or Lock Screen), and `yt://`/`yta://`/`net://`/`content://` guards.
