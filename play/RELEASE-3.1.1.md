# Google Play release 3.1.1

Published to the internal-testing tracks on 3 November 2026 (phone 08:09, Wear OS 08:12 Pacific);
both are available to internal testers. Nothing was left to send for review in either app's
Publishing overview. Production still waits on the closed test (see `TESTING.md`).

Fixes the celestial wallpaper (commit `5f752a8`):

- Switching the wallpaper on no longer resets the phone to its default wallpaper. Three jobs
  used to write the wallpaper at once and SystemUI read a half-written image.
- The home and lock wallpapers now update together every 15 minutes (the home screen used to
  update once a day), one write at a time; unchanged frames are not rewritten.

| App | Package | Bundle | SHA-256 |
|---|---|---|---|
| Phone | `com.metavirtuoso.sundial` | `16 (3.1.1)` | `6b009a11504b53ed4bd1ca689c71dbac4be71aeb4fefa5454f3a549d062a2c96` |
| Wear OS | `com.metavirtuoso.sundial.watchface` | `1000016 (3.1.1)` | `597152d99f6eab70c3f974dd9d38750e30685a71efc0ea02bbee2d7f47c3c5a6` |

The Wear OS bundle has no functional change; it keeps the phone and watch versions in step.

Release notes (en-US): "Fixes the celestial wallpaper: the home and lock screens now update
together every 15 minutes, and turning the wallpaper on no longer resets it to the default."
