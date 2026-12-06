# Scheduled homepage island handoff

Copy `home/events.json` into the root of `enivzoy/extindex` on its `main` branch so it is available at `home/events.json`. The app checks this file automatically; applying a holiday preset is not required. The island is separate from the theme, effect and interface language, and does not change saved homepage order. It appears at the top of the homepage only when an event is active and eligible titles are available. It is not shown in The Cave.

## Schedule and disable

`events` is an array of event objects. Dates are inclusive ISO dates (`YYYY-MM-DD`) interpreted in the user's local time. If dates overlap, the first active event wins. Change dates and title to suit your event; add another year-specific event for each future Chinese New Year, and verify its dates. The example dates match the optional Chinese New Year theme schedule in `themes/holidays/schedule.json`; edit both files if you want the same dates. The island itself does not apply or restore a theme or language.

To disable the island, publish `{ "events": [] }`, remove an event from the array, or set `"enabled": false` on an event or the root object. To change it, update the active event. The app checks on entering Home and every 15 minutes; expiration is checked every minute while Home is open. A missing or invalid file, unavailable AniList content, or an expired event leaves no event island. If only the translation source is unavailable, normal titles are used. The rest of the homepage still works. Publishing the handoff files is required before any island can appear.

## Event formats

Files must be valid UTF-8 JSON, at most 64 KiB, with no comments. The `events` array may contain at most 50 entries. Each event needs `id`, `title`, `start`, `end`, and `mode`; optional `enabled` defaults to true and `chineseTitles` to false. IDs must be unique, at most 64 characters, using lowercase letters and digits separated by single hyphens. Titles must be nonempty, at most 120 UTF-16 code units, with no leading or trailing whitespace or control characters. Keep titles readable; do not include markup or code.

The included example uses `"mode": "country"`, `"country": "CN"`, and `"limit": 21`. AniList supplies a selection of Chinese-origin animation sorted by popularity, so no titles need to be maintained manually. `country` is an uppercase two-letter AniList country code and `limit` is an integer from 1 to 50. Set `chineseTitles` to `true` to request Chinese names from the independently maintained `soruly/anilist-chinese` dataset; missing translations fall back to the app's existing title. These are translations, not proof of a title's origin. Setting it to `false` uses normal titles.

For a curated selection instead, replace the mode-specific fields with `"mode": "ids"` and an `"ids"` array of up to 50 distinct positive AniList media IDs (maximum 2147483647), in display order. An empty array displays no island. For example:

```json
{
  "events": [{
	"id": "example-event",
	"title": "Featured animation",
	"start": "2027-01-30",
	"end": "2027-02-13",
	"mode": "ids",
	"ids": [1, 5],
	"chineseTitles": false
  }]
}
```

The IDs above demonstrate syntax only; replace them with appropriate titles. Check eligibility and licensing before curating. The app applies its content and strict filters regardless of the index; unavailable or filtered entries are not displayed. Review the rendered result, translations and time-zone behavior before publishing.
