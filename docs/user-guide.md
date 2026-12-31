# User guide

## Playback and providers

- Automatic playback tries the Sub or Dub preference in **Settings > Player > Playback**. Availability depends on provider metadata and actual tracks. Older downloads without a recorded variant can still be played directly.
- **Settings > Servers** lets you prioritise or disable discovered servers. Discovery is not exhaustive and does not guarantee playback. Disabled servers are excluded from playback and downloads.
- Subtitle and audio tracks depend on the source; burned-in text cannot be disabled or restyled.
- Import supported WebAssembly providers under **Settings > Providers**. **Only import providers you trust.** A Ready status does not guarantee a working stream. Modules are limited to 4 MiB; network and execution restrictions apply. See [provider development](../creating-extension.md) for details.

## Discord Rich Presence

Enable **Discord Rich Presence** in account settings and open a manga chapter. The activity shows the title, current chapter, visible page and elapsed reading time. Page changes are grouped to avoid flooding Discord, and the timer continues across chapters. AniLife uses the related manga cover and AniList link only for a unique title match. Local books show generic reading activity without filenames. Returning to the chapter list ends the reading activity. This changes the AniLife activity card only. Discord manages your online or away indicator separately.

## Spotify

Open the music note in the sidebar or choose **Spotify** from the Ctrl+K page list. Choose music separately for **Home** and **Manga reader**. Use the music note on Home or in an open chapter to change the selection without leaving the page.

**Check Spotify** shows the Windows installation, recognized customization files, and connected account status. AniLife offers setup once per session when a desktop installation is missing or no known customization or Premium access is detected. Use **Check again** after changing your installation. Custom paths can be missed, and leftover files can look like modifications. The optional SpotX link opens a third-party GitHub page. AniLife never installs or modifies Spotify.

Spotify [Personal apps](https://developer.spotify.com/personal/documentation/web-api/concepts/scopes) cannot see your subscription. **Unknown** means the API did not disclose the plan. Use **Check my plan** to verify it on Spotify. Premium playback acceptance is reported only after you use the controls. Customization tools do not change your account's playback permissions.

- **Use a link**. Paste a Spotify track, album or playlist link from Share, optionally give it a name, and select Home or Manga reader. **Open in Spotify** works without account setup. Start playback there.
- **Connect an account**. For a personal build, create a Web API app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and register `http://127.0.0.1:43821/spotify/callback` as a redirect URI. Paste the public Client ID into AniLife, select **Connect Spotify**, then approve access in your browser. Never enter a client secret. A configured deployment can prefill the ID with `ANILIFE_SPOTIFY_CLIENT_ID`. Check [Spotify access tiers](https://developer.spotify.com/personal/documentation/web-api/concepts/access-tiers) before distribution.
- **Use your playlists**. Select Home or Manga reader beside a playlist. With Spotify Premium, start Spotify on your preferred device and select **Play selection** in AniLife. Pause and resume affect the currently active Spotify device, even if its music was started elsewhere. Navigation and page turns never start or switch music. Spotify keeps playing independently, so pause it before watching a video.
- **Disconnect and clear choices** removes both selections and the local Spotify session. Windows protects the saved refresh token and selections with DPAPI. To revoke the grant at Spotify, visit [Apps](https://www.spotify.com/account/apps/). AniLife sends no reading history or anime titles to Spotify, and never downloads audio.

## Optional desktop readers

Open **Settings > App > Experimental** and choose **Install** beside a reader. For offline installation, download its matching `.anilife` file from the same release and choose **Import** on that row. Each build accepts only its own verified packages. An updated desktop build may ask you to reinstall a reader before opening it.

| Reader | What it opens | File prefix |
| --- | --- | --- |
| Light novels | Local EPUB books | `anilife-light-` |
| Web novels | Saved TXT and HTML files, public HTTPS chapters with a direct connection | `anilife-web-` |
| Local comics | CBZ and ZIP archives, image folders and folders of comic archives | `anilife-comics-` |

Choose the file ending in `windows.anilife` or `linux.anilife` for your platform. **Readers** in the sidebar opens your only enabled reader directly or lets you choose between enabled readers. Disable a reader to hide it. **Remove** deletes just its package and keeps your books, bookmarks and reading progress.

Manga, Suwayomi and **Open local manga** remain built in. They work independently of Local comics.

## Experimental manga reader

Enable **Settings > App > Experimental > Manga**. This turns on local diagnostics while active. The Manga button appears beside Recap on regular anime detail pages. It uses the same secondary theme colors as Download and Recap.

**Local books.** Click **Manga > Open local manga** and select a CBZ, ZIP or folder of page images. Files are ordered numerically. A local book needs no server or provider. Individual pages are limited to 20 MiB and 32 megapixels.

**Extension sources.** As in [Suwayomi-JUI](https://github.com/Suwayomi/Suwayomi-JUI), a separate Suwayomi Server runs the manga extensions. AniLife is independent of the Suwayomi project. The server listens on `127.0.0.1` without a password, so other apps on the same computer can access it.

1. Open the puzzle-piece sidebar and choose **Manga**. Select **Set up Suwayomi**, review the terms, then select **Accept and install**. AniLife downloads [Suwayomi Server v2.4.2373](https://github.com/Suwayomi/Suwayomi-Server/releases/tag/v2.4.2373), verifies its SHA-256 checksum and starts it with the managed Java runtime. If you already run a compatible local server, AniLife detects it instead. Set the port and click **Connect** if it differs from 4567.
2. Choose an ExtIndex catalog or [Keiyoushi](https://github.com/keiyoushi/extensions). You can also paste an HTTPS `.pb` URL or open an index file or folder containing `index.pb`. Click **Browse index** after pasting. Local catalogs list packages available from matching repositories configured on the server.
3. Search for a trusted package and choose **Install**. Review the package and repository URL, then confirm. Suwayomi adds the repository if needed and installs the selected package. Local indexes and URLs containing query parameters only use repositories already configured in Suwayomi. Select the installed reading source.
4. A registered repository shows **Connected** with **Refresh** and **Remove repository**. Refresh updates Suwayomi’s catalog and reloads the selected index. Remove a package separately using the trash icon under **Installed providers**. Confirm the exact package or repository before removing it. **No eligible sources** means a package has no reading sources allowed by AniLife’s filters.
5. Open **Manga** on an anime page. **Automatic** searches up to three providers at once. It tries up to five title variants, including AniList adaptation names and aliases, and prefers one language per provider. Choose **Local source** to keep searches local or select a specific provider and language. If no online sources are available, Automatic uses the local library.
6. AniLife checks for chapters before opening a confident match. Select a result if several titles are plausible. **Start reading** and **Continue reading** open a chapter. AniLife remembers up to 100 verified anime, source and book ID combinations locally. **Change source** clears the saved choice for that title. If no source finds a match, the dialog offers **Manage extensions**. A failed or login-required search is reported separately.

Mixed catalogs such as MangaDex and Weeb Central can supply matches for the requested title and its aliases. Adult-only sources remain excluded. For equally matched titles in the same language, Automatic compares up to three sources at a time and favors the one with more distinct chapter numbers. Saved and manual choices take priority.

**Startup and storage.** The optional **Start Suwayomi when AniLife launches** switch is off by default. It starts an already verified installation only when Manga and ExtIndex are enabled. Choose **Stop server** to stop the managed process. Quitting AniLife or disabling Manga also stops it. AniLife leaves independently started servers alone. Windows stores the server in `%LOCALAPPDATA%\AniLife\runtime\suwayomi`, with a separate `data` directory for the library, history and extensions. Declining setup leaves local reading available.

**Reading.** Open **Reader controls** and choose **Single page**, **Vertical scroll**, or **Horizontal scroll**. Single page is the default. In horizontal mode, click the direction to switch between right-to-left and left-to-right. The mouse wheel advances in reading order. Drag to scroll or pan when zoomed. After reaching the bottom or far edge of a chapter, pause briefly and scroll forward again to open the next chapter if available.

Use the arrows or Page Up and Page Down to turn pages. Home and End jump to the first and last pages. Drag the slider to jump anywhere. Click the zoom percentage to reset. Esc closes controls or goes back. For server books, reading progress is sent to Suwayomi and incomplete chapters resume from the saved page. Nearby pages may load in advance without updating reading progress.

**Provider controls.** ExtIndex's `check.status` must return `OK` before AniLife can use either kind of extension. Refresh ExtIndex from the provider screen to check again. Central hosts can publish `.wasm` or AniLife `.json` anime modules and `.pb` manga catalogs in the ExtIndex `data/` directory. Catalogs are browsed on demand. Disabling providers stops AniLife’s managed server. Local books remain available.

## Notifications and recaps

- Episode notices run while AniLife is open; an airing notice does not guarantee a stream is available. Download notices and desktop pop-ups are optional; pop-ups depend on system support and permissions.
- Recap search sends the series title to YouTube; results may be unrelated or unavailable.
- Create a local episode mashup only using media you have permission to download and combine. It needs a known episode count, available episodes, FFmpeg, and substantial time, bandwidth and disk space.
- Finished videos are saved in the series' `Recaps` folder under your configured download location. Manage them under **Settings > Downloads**.
- Temporary files are cleaned up on completion or cancellation; after an unexpected shutdown, an unused `.anilife-recap-download-*` folder may need manual removal.

## Settings and appearance

- **Settings > Recommended** explains optional suggestions. Smart downloads is experimental: it uses bandwidth and storage, may delete older smart-downloaded episodes according to your deletion setting, and enables diagnostic logging. Review its settings before enabling it.
- Holiday and community presets require an available preset index and confirmation; **Apply all** does not change your theme. Save custom colours first: most presets replace the current stylesheet.
- The Chinese New Year preset can temporarily enable the Simplified Chinese preview and diagnostic logging. Previous theme and language settings are restored after the event unless changed manually.
- Effects and reduced-motion controls can disable overlays; effects are not drawn over playback. Optional offline menu ambience is under **Settings > App > Experimental**. Music credits are in `app/src/main/resources/ambience/CREDITS.txt`.

## Interface language

The optional Simplified Chinese interface preview is incomplete and enables diagnostic logging. Interface language and anime title display are separate settings; content, audio and subtitle preferences are unchanged. See the [localisation index](../LOCALISATION.md) for coverage.

If you cannot navigate the interface, close AniLife and launch it from PowerShell with `$env:ANILIFE_UI_FORCE_ENGLISH='1'; & "$env:LOCALAPPDATA\AniLifeApp\AniLife.exe"` (adjust for a custom install). Select English in settings, close AniLife, then run `Remove-Item Env:ANILIFE_UI_FORCE_ENGLISH`. The override does not change the saved preference itself. Developers can use `-Danilife.ui.forceEnglish=true` instead.

## Diagnostic logging

- Logging is **off by default**. Enable **Settings > Diagnostics** and reproduce the issue to collect diagnostics. While an opt-in experimental feature under **Settings > App > Experimental** is enabled, diagnostics are forced on and the switch is locked; the saved preference is restored when the last experimental feature is turned off.
- App, updater, provider and server logs: `%LOCALAPPDATA%\AniLife\logs`. Discord log: `%LOCALAPPDATA%\AniLife\discord-presence.log`. Older logs remain in `%APPDATA%\AniLife\logs`.
- Review logs for private information before sharing; redaction is best-effort. Turning logging off retains existing logs; update status markers and JVM crash dumps may still be created.
