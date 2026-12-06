# Theme index handoff

Copy the `themes` directory into the root of `enivzoy/extindex` on its `main` branch. AniLife fetches files only when a user chooses Load. The separate automatic homepage island uses `home/events.json`; see `home/README.md` for its handoff and independent schedule.

- `themes/holidays/schedule.json`: the date-based schedule for Settings > Appearance > Holiday preset. The selected filename is loaded from the same directory.
- `themes/community/recommended.json`: the community recommendation under Settings > Recommended. Replace its JSON object when choosing another community theme.
- `themes/holidays/recommended.json`: the original Christmas recommendation, retained for compatibility with earlier clients. New clients use the schedule instead.

All referenced holiday and seasonal files must be published alongside the schedule. A missing or invalid file leaves the user's current theme unchanged and displays an error. No theme is applied automatically; users confirm after each load. Previously applied colors and effects remain saved when offline.

## Holiday schedule

`schedule.json` has one `schedule` array with 1 to 100 entries. Each entry has `start`, `end`, `file`, and optionally `year`. Dates are inclusive `MM-DD` strings, interpreted using the user's local date. Recurring ranges may cross New Year (for example `12-31` through `01-07`). A year-specific range must not cross New Year; split it into two entries if needed. Entries are checked in order, and the first match wins, so put holiday overrides above the four seasonal fallback ranges. Keep fallbacks covering the entire year. Filenames must be lowercase letters, digits and hyphens followed by `.json`, with no paths or URLs.

The example schedule uses spring from February through April, summer May through August, autumn September through November, and winter December through January; this is a customizable example, not a universal definition of seasons. Christmas, New Year's, Halloween and Thanksgiving override those ranges. Chinese New Year dates change each year, so year-specific examples are provided for 2027 and 2028; the maintainer must add future years and verify dates. Without an entry for a year, the seasonal fallback is used. Change dates or file references in the schedule to adjust future recommendations without an app update. Changes take effect on the next explicit Load.

## Theme file format

Each file must be valid UTF-8 JSON, at most 32 KiB, with exactly these fields:

- `name`: nonempty string, maximum 80 characters.
- `description`: string, maximum 200 characters.
- `effect`: one of `NONE`, `SNOW`, `RAIN`, `CLOUDS`, `LANTERNS`, `BIRDS`, `INSECTS`, `LEAVES`, `PETALS`, `STARS`, `BUBBLES`, or `FIREFLIES`.
- `colors`: nonempty object mapping AniLife's existing theme token names to `#RRGGBB` or `#RRGGBBAA` strings. Alpha is last, in CSS order. See AniLife's `ThemeCss.tokens` for the supported names. Unspecified tokens retain normal defaults. Keep text/background pairs legible and avoid transparent text.

Do not add URLs, code, comments, unknown fields, or executable content to the JSON. Review changes and test the theme in AniLife before publishing. The client rejects unknown tokens and effects, invalid files, redirects and oversized responses; HTTP failures are displayed to the user. Theme selection never changes the user's Effects or reduced-motion preferences.
