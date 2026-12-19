<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="brand/triptych-dark.png" />
    <img src="brand/triptych-light.png" width="120" alt="Triptych logo" />
  </picture>
</p>

<h1 align="center">Triptych</h1>
<p align="center">A sleek, Spotify-styled music client for your own Jellyfin server.</p>

<p align="center">
  <a href="https://github.com/greenythebeany/triptych/releases">
    <img src="download_icon.png" alt="Download Triptych" height="160">
  </a>
</p>

<p align="center">
  <sub>More on the <a href="https://triptych.greenybeany.dev/">Triptych website</a></sub>
</p>

---

Triptych is a personal music client for a self-hosted Jellyfin server. It logs into your own server with your own library and gives you a modern, Spotify-like listening experience across desktop and Android, without any of the server-side bloat of a general-purpose media app.

> [!IMPORTANT]
> ## Triptych 2.6.0: real music videos in Now Playing
> The song's **actual music video now plays behind Now Playing**, Spotify-Canvas style: smooth HD video (mostly 1080p), not a GIF. It fills the whole player on phones and the top of the side panel on desktop, with the lyrics underneath. On a phone, tap the video to see all of it, and tap again to bring the player back.
>
> It works out of the box, and it gets **instant** with the new **Triptych Music Video Data** plugin for your Jellyfin server, which finds every song's video ahead of time. Two minutes to set up: **[Music videos: setup](#music-videos-setup)**.
>
> Also new: tap an artist's name to open their page, a seek bar that lands where you let go, lyrics that no longer give up when a source is busy, Ctrl+↑/↓ for volume, and the Android notification always showing the right cover.

## Showcase

https://github.com/user-attachments/assets/4d5fa0a4-d05b-4bf4-8921-1810018c48fb



## Features

- Full library browsing: Home, Search, All Songs, Liked Songs, Genres, Albums, Artists, and Playlists
- Music on this device: on desktop, pick one or more folders and Triptych plays the audio files in them (MP3, FLAC, M4A/AAC, Ogg, Opus, WAV) with their tags and cover art. Use it on its own without a Jellyfin server ("Use music on this device" on the sign-in screen), or next to your server, where the local songs show up in the same library. Likes, play counts and playlists for local songs stay on the device; `.lrc` files next to a song and lyrics embedded in its tags are used for lyrics. Folders and Rescan are in Settings → Music on this device. On Android, Triptych reads the phone's own music library (the songs other music apps see) after you allow access to music
- Music videos in Now Playing: the song's official music video plays behind the player (from your own Jellyfin Music Videos library, or Apple's 30-second HD previews), found ahead of time by the optional [Triptych Music Video Data](#music-videos-setup) plugin. The cover stays on battery saver, data saver and slow connections
- Mixes made from your listening on Home: Old Gems (songs you loved but haven't played in months), Upbeat and Chill (measured from the audio itself, so they work for any language), and genre mixes like Asian (K-pop, J-pop, Ado...) or Rap & Hip-Hop from real genres (Deezer's, plus Japanese/Korean/Chinese titles), not just your file tags
- Gapless playback with optional crossfade (0-12 seconds) between tracks
- ReplayGain-based volume normalization, using loudness data from your server
- Synced lyrics for the currently playing track, with the current line easing into focus as it's sung. Your own Jellyfin server, lrclib.net, NetEase Cloud Music and Kugou are all asked at once and the best synced match is taken as soon as it arrives; plain lyrics (also from lyrics.ovh) only when nobody has synced ones. Titles are matched loosely ("feat.", "Remastered 2011", "- Live", brackets, accents and Chinese/Japanese/Korean titles) and checked against the song's length, and lyrics are cached per song and fetched ahead for the next song
- Word-by-word lyrics (part of Dynamic animations, Settings → Appearance): each word fills in and grows as it's sung, using real word timing where a source has it (Kugou, enhanced LRC) and an estimate otherwise; it redraws every frame, so it uses more battery
- Animations: Dynamic or Static (Settings → Appearance); Static turns every animation off, word-by-word lyrics included (lyrics, menus, the nav dot, player buttons), and it switches to Static by itself while battery saver / Low Power Mode is on
- 19 languages, including Simplified Chinese, Traditional Chinese, Japanese and Korean; the first start follows your system language
- Queue view with shuffle and repeat modes, plus smart shuffle: tap shuffle again and everything after the song you picked is recommended songs from your own library that sound close to it (related artists, artists you play together, features and genres)
- Native lock-screen and notification media controls on Android, including playback that survives the app going to the background
- Discord Rich Presence on desktop: shows what you're currently listening to, with cover art
- Custom CSS support for further tweaking the look of the app, including a set of ready-made community color schemes (see [Themes](#themes) below)
- Three interface styles (Spotify, Apple Music or Nothing), light and dark themes, a choice of accent colors, plus a blurred cover-art background option
- "Jam on paw level": an optional cat that bounces along with the actual bass of whatever's playing
- 15 language translations (English, French, German, Slovak, Czech, Spanish, Polish, Russian, Ukrainian, Norwegian, Swedish, Finnish, Danish, Dutch, Italian) with more welcome via contribution
- Desktop app built with Electron, Android app built with Capacitor, with one-click in-app updates on desktop

## Installation

Grab the latest build from the [Releases](https://github.com/greenythebeany/triptych/releases/latest) page:

- **Windows**: download and run the installer (`.exe`)
- **Android**: download the `.apk` and install it (you will need to allow installs from your browser or file manager the first time)

On first launch, enter the address of your own Jellyfin server and sign in with your Jellyfin account.

## Use it in a browser

No install needed: open **[triptych.greenybeany.dev/app](https://triptych.greenybeany.dev/app/)** in Chrome, Firefox, Edge or Safari. The browser talks to your server directly, so two things have to be true:

- **Your server is reachable over HTTPS.** The page is served over HTTPS, and browsers block requests from it to plain `http://` addresses (mixed content). Put Jellyfin/Navidrome behind a reverse proxy with a certificate (Caddy, nginx, Traefik, a Cloudflare or Tailscale tunnel) and sign in with the `https://` address.
- **Your server allows the site's origin (CORS).** Jellyfin and Navidrome answer cross-origin requests out of the box. If you run a reverse proxy that adds or strips CORS headers, let it allow `https://triptych.greenybeany.dev` (methods `GET, POST, DELETE, OPTIONS`; headers `Authorization, X-Emby-Authorization, Content-Type`). For example, in nginx: `add_header Access-Control-Allow-Origin https://triptych.greenybeany.dev always;` plus a `204` answer to `OPTIONS` with the same methods and headers.

If either is wrong, the login screen says so. Desktop-only and phone-only features (music folders on this device, downloads, Discord Rich Presence, system media controls, the NetEase/Kugou lyrics sources, system volume) are hidden in the browser.

## Music videos: setup

Triptych 2.6.0 plays the song's music video behind Now Playing. There are three places it can come from, tried in this order:

1. **Your own videos:** a **Music Videos** library on your Jellyfin server (or an album's theme video in its `backdrops` folder). Name each video after its song, with the artist in the tags or folder. Full quality, and the only way to get videos Apple doesn't have (most Slovak rap, YouTube-only songs).
2. **The Triptych Music Video Data plugin** (recommended): it finds every song's official music video on Apple ahead of time and keeps the match on your server, so the video starts the moment the song does, on every device.
3. **Without the plugin**, the app searches Apple itself when a song starts. It works, but the video appears a second or two later, and each device searches on its own.

Only links are kept; the videos stream from Apple and nothing is downloaded to your server. Toggle it in **Settings → Appearance → Canvas videos** and **Music videos from Apple**.

### Install the plugin (Jellyfin 10.11)

1. In Jellyfin, open **Dashboard → Plugins → Repositories** (**Manage repositories**) and add one:
   - **Name:** `Triptych`
   - **URL:** `https://github.com/greenythebeany/triptych/releases/latest/download/jellyfin-plugin-manifest.json`
2. Go to **Catalog**, open **Triptych Music Video Data** (under Metadata) and click **Install**.
3. Restart Jellyfin (**Dashboard → Restart**).
4. That's it. The first scan starts by itself. Watch it under **Dashboard → Scheduled Tasks → Triptych → Find music videos** (about an hour per 1,000 songs; afterwards only new songs are looked up, at every start and daily). Songs not scanned yet are looked up the first time they play.

The plugin's page (**Dashboard → Plugins → Triptych Music Video Data**) shows how many songs have a video, and has the scan pace, the App Store country and **Forget all results**.

**Change or remove a song's video:** open the song's **Edit Metadata → External IDs → Apple Music Video**. Paste another video's Apple ID (the number at the end of its `music.apple.com/.../music-video/...` link), or clear it to turn the video off for that song.

Manual install, building from source and more: [`jellyfin-plugin/README.md`](jellyfin-plugin/README.md).

## Themes

Triptych ships a handful of built-in accent palettes, but you can also drop in a full community color scheme through **Settings → Advanced → Custom CSS** — paste one line in and it takes effect immediately, no restart needed:

| Preview | Theme | `@import` line |
| --- | --- | --- |
| ![Catppuccin Mocha](src/themes/previews/catppuccin-mocha.png) | Catppuccin Mocha | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/catppuccin-mocha.css');` |
| ![Catppuccin Macchiato](src/themes/previews/catppuccin-macchiato.png) | Catppuccin Macchiato | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/catppuccin-macchiato.css');` |
| ![Catppuccin Frappé](src/themes/previews/catppuccin-frappe.png) | Catppuccin Frappé | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/catppuccin-frappe.css');` |
| ![Catppuccin Latte](src/themes/previews/catppuccin-latte.png) | Catppuccin Latte | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/catppuccin-latte.css');` |
| ![Dracula](src/themes/previews/dracula.png) | Dracula | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/dracula.css');` |
| ![Nord](src/themes/previews/nord.png) | Nord | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/nord.css');` |
| ![Gruvbox Dark](src/themes/previews/gruvbox-dark.png) | Gruvbox Dark | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/gruvbox-dark.css');` |
| ![Gruvbox Light](src/themes/previews/gruvbox-light.png) | Gruvbox Light | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/gruvbox-light.css');` |
| ![Tokyo Night](src/themes/previews/tokyonight.png) | Tokyo Night | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/tokyonight.css');` |
| ![Rosé Pine](src/themes/previews/rose-pine.png) | Rosé Pine | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/rose-pine.css');` |
| ![Rosé Pine Moon](src/themes/previews/rose-pine-moon.png) | Rosé Pine Moon | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/rose-pine-moon.css');` |
| ![Rosé Pine Dawn](src/themes/previews/rose-pine-dawn.png) | Rosé Pine Dawn | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/rose-pine-dawn.css');` |
| ![Kanagawa](src/themes/previews/kanagawa.png) | Kanagawa | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/kanagawa.css');` |
| ![Solarized Dark](src/themes/previews/solarized-dark.png) | Solarized Dark | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/solarized-dark.css');` |
| ![Solarized Light](src/themes/previews/solarized-light.png) | Solarized Light | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/solarized-light.css');` |
| ![system24](src/themes/previews/system24.png) | system24-inspired | `@import url('https://cdn.jsdelivr.net/gh/greenythebeany/triptych@main/src/themes/system24.css');` |

The theme source files live in [`src/themes/`](src/themes/) if you want to tweak one or build your own.

### Making your own theme

Start from [`src/themes/template.css`](src/themes/template.css) — it lists every CSS custom property the app's colors are built from, with a short comment on what each one controls. Fill in your colors, paste the whole thing into Settings → Advanced → Custom CSS to preview it live, and once you're happy, save it as `src/themes/your-theme-name.css` and open a PR to get it listed in the table above.

## Discord Rich Presence

On desktop, Triptych shows your currently playing track on your Discord profile, with cover art. It connects to your local Discord client automatically — the one extra step is authorizing the app once via **Settings → Audio → Discord Rich Presence → Connect** (or open [this link](https://discord.com/oauth2/authorize?client_id=1534197353056174180) directly).

Cover art is looked up externally by artist/album rather than pulled from your Jellyfin server, since Discord requires images to be served over HTTPS and most self-hosted Jellyfin setups are plain HTTP/LAN-only.

## Building from source

```bash
npm install
npm start          # run the desktop app
npm run dist        # build a Windows installer
```

The Android project lives in `android/` and is a standard Capacitor project — open it in Android Studio, or build from the command line with `./gradlew assembleRelease` after setting up your own signing keystore in `android/keystore/keystore.properties`.

## What's new in 3.1.2: Android Auto, properly

- **Home in the car:** your Made For You mixes, Recently played, pinned albums and Recently added, with Liked songs and Downloads at hand. Albums, artists, playlists and mixes open when tapped.
- **Triptych's look in the car:** mix tiles drawn like the app's (red duotone covers, dot grid, names in dot matrix), and dot-matrix icons for the tabs and the like, shuffle and repeat buttons.
- **Like, shuffle and repeat in the car:** next to the skip buttons. Liking works even with the app closed; shuffle in the car is the app's shuffle.
- **Shuffle play** at the top of every album, playlist and artist.
- **Downloads in the car:** play downloaded songs with no connection, marked as downloaded.
- **Search in the car** lists songs, albums and artists separately.
- **Navidrome and other Subsonic servers** can be browsed in the car too.
- The player shows the album under the song ("Artist · Album"), and the notification and car show the Triptych logo.
- Signed out? The car tells you to open Triptych on your phone and sign in.

## What's new in 3.1.1

- **Android Auto:** Triptych shows up in the car. Browse Recently played, Albums, Artists and Playlists (Liked songs first), search, or ask for a song by voice. A song picked in the car plays on through the rest of its album or playlist.
- **Native playback on Android:** music now plays in Android's own media player instead of the app's web view. It keeps going in the background and after closing the app, and the notification, lock screen, Bluetooth and steering-wheel buttons control it. Pressing play on headphones or when the car connects picks up where you left off.
- **Seeking at lower quality on Android:** converted streams now jump straight to the new time and show the right song length.
- **Play counts:** songs that finish while the app is closed still count once you open it again.
- Crossfade isn't available on Android anymore (songs still play gapless).

## What's new in 3.1.0

- **OLED care on the full-screen player:** the cover art, music video and their fades no longer move with the pixel shift, so no gap opens at the edges. On phones the player also reaches past the screen edges, so the shift never shows a strip.

## What's new in 3.0.0: Made For You

- **Mixes made from your listening on Home**, in "Made For You" (now above "Jump back in"):
  - **Most Played** (50 songs) follows what you play lately, so a song you stopped playing slides down.
  - **On Repeat** holds up to 50 songs.
  - **Old Gems:** songs you loved but haven't played in two months.
  - **Upbeat** and **Chill**, measured from the music itself: Triptych listens to a short low-quality clip of the songs you play, in the background, and keeps only a few numbers per song.
  - **Scene mixes** like **Asian** (K-pop, J-pop, Ado...), **Rap & Hip-Hop**, **Rock** or **Pop**, from Deezer's genres for your artists, not Jellyfin's tags. Mostly songs you play, plus some you haven't from the same artists and scene.
  - Mixes change once a day. Each has its own cover, in accent and black with the dot font in the Nothing look, and the mix and playlist pages get a matching background.
- **The card you're playing lights up**, and the mix page's play button shows pause only when the mix is what's playing.
- **Wrapped:** a pulsing dot on **Stats** in the sidebar and bottom bar during December, instead of a banner on desktop.
- **Phones:**
  - Artist names open the artist only from the full-screen player; elsewhere a tap plays the song.
  - OLED care also dims the like and download buttons in the full-screen player.
- **Music videos:** a song that had no video is looked up again after 10 minutes, so one your server's plugin found later shows up.

## What's new in 2.6.6: Triptych Wrapped

- **Wrapped is open all December**, from the 1st to the 31st: your year in music as a tap-through story (minutes listened, a drumroll for your top artist, top songs, biggest month). It opens by itself the first time you start the app in December and stays on Home and Stats until the month ends. The date comes from your server's clock, so changing the date on your device doesn't open it early
- Plus everything from 2.6.5 below: OLED care against burn-in

## What's new in 2.6.5

- **OLED care** (Settings → Appearance): against burn-in on OLED laptops, monitors and phones. The app moves by a pixel or two every few minutes, and the title bar, sidebar, player bar and phone controls dim after a minute without touching anything; any mouse move, tap or key brings them back
- Plus everything from 2.6.4 below: Triptych in your browser, lyrics for "feat." songs and music videos for Japanese, K-pop and Slovak songs

## What's new in 2.6.4

- **Triptych in your browser:** the app now also runs at [triptych.greenybeany.dev/app](https://triptych.greenybeany.dev/app), nothing to install. It runs entirely in your browser and talks straight to your own server; the website doesn't take any data from your server or your account. Your server needs to allow the site (see "Use it in a browser")
- **Lyrics for "feat." songs:** a song like "Take Me to the Beach (feat. Ado)" gets the version with Ado's parts, not the solo version's lyrics. Lyrics saved before are looked up again once
- **Music videos for Japanese, K-pop and Slovak songs:** Apple's Japanese store is searched for Japanese titles and J-pop/anime artists, your own country's store comes first (Slovak artists have more videos in the SK/CZ stores), and every part of a title counts ("うっせぇわ - Usseewa", "강남스타일 (Gangnam Style)"). In the Triptych Music Video Data plugin (1.0.1, update it from Jellyfin's catalog) and in the app
- **Privacy Policy and Terms of Use** updated for the browser version and for music videos from Apple (and the Music Video Data plugin)
- Plus everything from 2.6.3, 2.6.2 and 2.6.0 below: real music videos in Now Playing, the Triptych Music Video Data plugin, the music video icon, the player bar heart and the phone mini player fix

## What's new in 2.6.3

- Phones: tapping the mini player's artist opens the player again (it opened the artist's page by accident), and the mini player has no heart; the full-screen player keeps both
- Linux releases ship the AppImage even when the Snap Store is down (2.6.2's AppImage came late because of that)
- Plus everything from 2.6.2 and 2.6.0 below: the music video icon, the player bar heart on desktop, real music videos in Now Playing and the Triptych Music Video Data plugin

## What's new in 2.6.2

- Songs that have a music video get a small, subtle icon next to the title in song lists (film strip by default; pick another one or turn it off in Settings → Music video icon). It marks the songs the Triptych Music Video Data plugin found a video for
- A heart next to the song's title and artist in the player bar, to like or unlike what's playing
- The heart, add and download buttons in song lists are round again (they were squeezed into ovals)
- Plus everything from 2.6.0 (details below):
  - **Real music videos in Now Playing**: the song's official music video plays behind the player in smooth HD, from your own Jellyfin videos first, then Apple's 30-second previews. GIPHY and its API key are gone
  - **The Triptych Music Video Data plugin** for Jellyfin finds every song's video ahead of time, so it starts instantly ([setup](#music-videos-setup))
  - On phones, tap the video to see all of it; desktop shows it at the top of the Now Playing panel
  - Tap an artist's name to open their page, with combined credits like "Nerieš, Separ" split per artist
  - The seek bar lands where you let go, also at lower streaming quality
  - Lyrics retry a busy source instead of showing "No lyrics found"; remixes fall back to the original song
  - Ctrl+↑ / Ctrl+↓ for volume; the Android notification always shows the right cover; the player opens the way you left it

## What's new in 2.6.0

- **Real music videos in Now Playing** (see [Music videos: setup](#music-videos-setup)): the song's official music video plays behind the player in smooth HD instead of a GIF, from your own Jellyfin videos first, then Apple's 30-second previews. GIPHY is gone, and so is the API key.
- **New Jellyfin plugin, Triptych Music Video Data:** it finds every song's video ahead of time, so it starts instantly. It ignores accents ("Nerieš", "Måneskin"), matches co-artists, and shows the pick under Edit Metadata → External IDs, where it can be swapped or cleared.
- **Phones:** tap the video to see all of it (the gradient, controls and lyrics step aside and the title slides down); tap again to bring them back. Lyrics under the video sit on solid black (white in light mode).
- **Desktop:** the video fills the top of the Now Playing panel and fades into it above the lyrics. Your Tailscale or remote link to the server no longer switches Apple's videos off.
- **Tap an artist's name** in a song list, the player bar or Now Playing to open their page. Combined credits like "Nerieš, Separ" become one link per artist.
- **Seek bar:** lands where you let go, also at lower streaming quality. It used to snap back, or play from 0:00 while showing 1:30. It doesn't fight your finger while you drag.
- **Lyrics:** a busy lyrics source is tried again by itself instead of showing "No lyrics found" (most Slovak lyrics come from that source). Remixes fall back to the original song's lyrics.
- **Ctrl+↑ / Ctrl+↓** (Cmd on Mac) change the volume, also while held.
- **Android:** the notification, lock screen and widgets always show the current song's cover, not the previous one's.
- The player opens the way you left it (phone and desktop remembered separately).
- Search and the Artists page no longer list combined credits ("A/B", "A, B") as extra artists. Album and artist pages show a normal pointer and no longer drag songs.

## What's new in 2.5.1

- Canvas GIFs: sharp HD clips (up to 1080p) from the artist's own GIPHY channel -- the song's clip when there is one, else a different one of the artist's clips per song
- Many more songs found: long titles ("From the Motion Picture...", "feat.", "Remastered"), co-artists, names like Ke$ha; no more still title cards or other artists' GIFs
- Every result is remembered for 30 days, so a free GIPHY key's 100 searches an hour go a long way
- Wide windows: the canvas fills the top of Now Playing behind the title and fades out above the lyrics; phones stay full screen. No blur once it's in focus
- Settings: step-by-step guide to getting a free GIPHY key (also below)

GIPHY was replaced by real music videos in 2.6.0, so there's no key to set up anymore.

## What's new in 2.5.0

- Canvas: a looping video fills the Now Playing screen, Spotify-style -- your server's own (an album's theme video, or a music video with the same title), else a GIF of the song from GIPHY (add your free GIPHY key in Settings)
- Fades in softly with a gentle blur, behind a gradient that keeps the title and controls readable (black in dark mode, light in light mode)
- The cover art stays on battery saver, data saver and slow connections; turn GIFs or the whole canvas off in Settings

## What's new in 2.4.6

- Windows: your own app icon also shows on the Desktop, Start menu and pinned-taskbar shortcuts (Reset puts the original back)
- Smooth dropdown arrows in Settings instead of jagged ones

## What's new in 2.4.5

- Windows: choosing another app icon updates the taskbar right away (it kept showing the previously picked image)

## What's new in 2.4.4

- Windows: the window can always be resized and dragged again (a saved size as big as the screen left its edges off-screen), and the maximize button switches to restore
- Desktop: your own app icon now shows on the taskbar too, not only in the window
- Windows: updating from 2.4.2 no longer stops at "Triptych can't be closed"
- Plus everything from 2.4.3 below: Navidrome servers and your own app icon

## What's new in 2.4.3

- Navidrome: sign in to a Navidrome (OpenSubsonic) server as well as Jellyfin; browse, play, like and use playlists the same way. Settings sync, listening history sync, Connect, playlist cover upload and artist pictures stay Jellyfin-only
- Desktop: pick any image as the app icon in Settings → Appearance; it becomes the window, taskbar and dock icon; Reset brings the default back

## What's new in 2.4.2

- Phone lock screen and notification: the real song length and progress (they showed the song as finished when streaming at lower quality), square covers, covers for downloaded songs, and no more "playing" notification when Triptych is closed
- Smoother everywhere (Dynamic): toggles, switches, the accent-color picker and dropdown menus move like a drop; dropdowns are in-app lists that unroll; page titles type themselves in (Nothing look); buttons bounce; phone tabs slide; windows close the way they open
- Desktop: the Now Playing panel slides in and out, a small arrow brings it back, a queue button and click-to-mute in the player bar, and no duplicate buttons in the panel
- Sidebar: playlists and pinned albums in one list, in any order you drag them into
- Queue dragging keeps up with fast drags; the lyrics catch up when you reopen the phone player
- Lyrics: odd lookalike letters and codes like "&apos;" fixed, and lrclib is asked more gently
- Settings shows Static while battery saver forces it

## What's new in 2.4.1

- Smart shuffle: tap shuffle twice and, after the song you pick, the queue fills with recommended songs from your own library (related artists from Deezer, artists featured together on your songs, what you play in the same sittings). Removing one means "not this one again"; Settings → Privacy → "Online related artists lookup" turns the Deezer part off
- "Because you listened to …" on Home uses the same, better recommendations
- Animations: Static or Dynamic (Settings → Appearance). Static turns every animation off; battery saver / Low Power Mode switches to Static on its own
- Music on this device on Android: the phone's own music library, on its own or mixed into your Jellyfin library
- The app version is shown at the bottom of Settings

## What's new in 2.4.0

- Music on this device (Windows, Mac, Linux): play music files from folders on your computer, on their own without a Jellyfin server, or mixed into your Jellyfin library (Settings → Music on this device). Android and iPhone follow in 2.4.1
- Smoother everywhere: the sidebar highlight slides between pages, the red dot travels like a drop in the Nothing look (sidebar and phone tab bar), and the account menu opens out of your avatar
- Downloaded songs show their cover on the lock screen, in notifications and in the Windows media flyout, even when your server can't be reached
- Lyrics catch up right away when you reopen the phone player or come back to the app
- Lyrics with a Cyrillic lookalike hidden in a Latin word (e.g. "Prеsne") no longer show one letter in a different font in the Nothing look
- New installs start in the Nothing look with its red accent
- Everything from 2.3.1 and 2.3.2 too: lyrics from five sources at once with smarter matching, word-by-word lyrics, a smooth line highlight, Simplified and Traditional Chinese, Japanese and Korean, and Mac downloads

## What's new in 2.3.2

- Word-by-word lyrics (Settings → Appearance, off by default): each word fills in and grows as it's sung. Real word timing comes from Kugou and lrclib where a song has it, with an estimate from the line timing otherwise. It redraws every frame, so it uses more battery
- Lyrics priority with it on: word-by-word, then line-synced, then plain lyrics
- Also new since 2.3.0 (from 2.3.1): lyrics from five sources at once (your Jellyfin server, lrclib.net, NetEase Cloud Music, Kugou, lyrics.ovh) with no more false "Couldn't load lyrics", smarter matching for "feat."/"Remastered"/"Live" and YouTube-style titles, lyrics cached and fetched ahead, a smooth highlight that glides between lines, Simplified and Traditional Chinese, Japanese and Korean, and Mac downloads (Apple silicon and Intel)

## What's new in 2.3.1

- Lyrics that show up: your Jellyfin server, lrclib.net, NetEase Cloud Music and Kugou are asked at the same time for synced lyrics, with lyrics.ovh as a plain-text fallback, and the best synced match appears as soon as it arrives
- No more false "Couldn't load lyrics": lrclib's "server busy" answers for songs it doesn't have no longer count as an error, and Triptych now identifies itself to lrclib and honours its rate limit
- Smarter matching: "feat.", "Remastered 2011", "- Live", "Official video", YouTube-style "Artist - Title (… Soundtrack)" uploads, titles in brackets, accents and Chinese/Japanese/Korean titles, checked against the song's length
- Lyrics are cached per song on your device and fetched ahead for the next song, so they appear instantly
- Smooth synced lyrics: the current line fades in and grows, and the lyrics glide to it instead of jumping, even with Windows animation effects turned off
- Simplified Chinese, Traditional Chinese, Japanese and Korean, with proper CJK fonts in all three looks; the first start follows your system language

## What's new in 2.3.0

- Triptych now has its own app id (`com.triptych.app`) everywhere, so nothing is called JellyWave anymore
  - **Windows / Linux**: update as usual. Your data folder moves from `JellyWave` to `Triptych` on the first start, and the installer removes the old JellyWave entry; login, settings, downloads and stats stay
  - **Android / iPhone**: Triptych installs as a new app next to JellyWave. Sign in once, then uninstall JellyWave. Settings and listening stats come back from your server; downloaded songs have to be downloaded again
- A new Windows installer: Triptych artwork, a welcome page in your language, and the license agreement to accept

## What's new in 2.2.0

- JellyWave is now **Triptych**: new name, new logo (three bars; in the app the right one takes your accent colour). Your login, settings, downloads and listening stats carry over, and 2.1.0 updates to it like any other version
- Every language fully translated: all 15 languages now cover every screen, setting and message (Wrapped, Import, Storage, the legal menu and more), instead of falling back to English
- Listening calendar by month: each month is its own labelled block, and the calendar wraps on phones instead of needing a sideways scroll

## What's new in 2.1.0

- Search by lyrics: turn it on in Settings → Privacy and Triptych quietly indexes your library's lyrics on your device; then type a line you remember in Search to find the song ("Found in lyrics", with the matching line)
- Listening calendar on the Stats page: a dot for every day of the year, brighter the more you listened, with your number of listening days and longest streak
- Total length on albums, playlists, mixes, Liked Songs and Downloads ("19 songs · 1 hr 14 min")
- Only real plays count: a song counts once at least half of it (or 4 minutes) was heard; skipped songs no longer add plays or leave a resume point
- Listening time no longer shows 0 after an update or reinstall: only one Triptych runs at a time, Stats waits for your other devices' time, and it syncs every 30 seconds and right before an update
- Searching an artist shows them once, not every "feat." / "&" collaboration as a separate artist
- Discord: the cover art now reliably shows on your status for everyone (fewer, combined updates so Discord doesn't drop them)
- Desktop: the window remembers its size, position and maximized state

## What's new in 2.0.7

- Nothing style, light mode: the back/forward arrows at the top of artist pages no longer disappear over the artist photo

## What's new in 2.0.6

- Nothing style: a new "Dotted sliders" switch (Settings → Appearance) turns the dotted seek and volume bars into plain lines, and back

## What's new in 2.0.5

- A third interface style, Nothing, inspired by Nothing OS: black, white and grey with one red accent (which follows the accent color you pick), dot-matrix headings, titles and lyrics, small monospaced labels, thin outline icons, rounded widget-style cards and Settings groups, dotted seek and volume bars, and a full-screen player on a faint dot grid whose cover shrinks while paused
- Small phones (down to 320 x 568, like the iPhone SE): the full-screen player keeps the cover big and tightens the header, title and controls instead, so the volume slider and lyrics are no longer pushed off the bottom, in every style
- Settings on narrow screens: rows with button groups (Theme, Interface style) stack, with the buttons in one even row instead of wrapping
- iPhone: music keeps playing in the background and with the silent switch on, the lock screen / Control Center player always has previous/next and responds, and the volume slider follows the volume buttons again after calls, Siri or switching apps
- Lock screen and headphone play/pause now do exactly what was pressed (they used to toggle)

## What's new in 2.0.4

- A Spotify-style queue: songs you add play in the order you added them, before the rest of the album or playlist, shown separately under "Next in queue" (with a Clear button). They survive starting a new album, shuffling and jumping ahead. While you drag a song to reorder, the other upcoming songs dim
- Automatic streaming quality now actually adapts: it measures your connection and picks original quality or 320/192/96 kbps, re-checking every few minutes and when the network changes (Settings shows what it's using)
- Faster on slow connections: cover images are requested at the size they're shown on your screen, and the next song only preloads once the current one is fully downloaded
- Phones: the "Automatic update check" switch now shows and is respected; Settings no longer shows empty section headings
- Settings layout fixes (long dropdown options, the About credits)

## What's new in 2.0.3

- Pick up where you left off: the queue, song and position are restored (paused) the next time you open Triptych
- A smarter Home: Jump Back In, "Because you listened to…" and Newly Added rows
- Wrapped: all December (1st to 31st) your year in music waits as a tap-through story (minutes listened, a drumroll for your top artist over their own background and logo, top songs, biggest month); it opens by itself the first time you start the app in December and stays on Home/Stats until the month ends
- Real listening time: stats count the seconds you actually listen, summed across your devices, instead of plays × track length
- Settings → Storage: see and clear downloaded songs; haptic feedback can be turned off on phones
- Fixed the phone's lyrics sheet sometimes showing an old queue above the lyrics, and icons sitting slightly high in their buttons

## What's new in 2.0.2

- Accent colors are back, for both interface styles: Default (Spotify green / Apple red), Blue, Green, Red, Magenta, Purple, Pink, Orange, Yellow, Teal, Brown and Monochrome
- More lyrics sources: if lrclib.net doesn't have a song, Triptych now also checks your own Jellyfin server's lyrics (`.lrc` files / embedded lyrics) and then lyrics.ovh
- Phone volume: the slider now follows the volume buttons instantly on Android, and controls and follows the iPhone's volume on iOS
- iPhone: logging in with a server IP address (e.g. a Tailscale `100.x` address) now works, not just a hostname
- Library is now a clean list (icon, name, chevron) in both styles, and genre tiles lose their gradient
- Apple Music style: shuffle and repeat clearly show when they're on
- Tap the top of the phone's full-screen player to close it
- Fixed the language dropdown showing white-on-white, a hidden switch knob with Monochrome, and the like heart sitting slightly high

## What's new in 2.0.1

- Artist pages: the banner now runs up behind the top bar in the Apple Music style too, and the back/forward and profile buttons get a dark backing over the photo so they stay readable
- Apple Music style: smoother volume and seek sliders (the fill now tracks your finger exactly), and song lists without the alternating row stripes
- Centered the like icon in the full-screen player
- The "What's new" popup now also shows when updating straight from 1.0.x to a later 2.x version
- Updated screenshots

## What's new in 2.0.0

A big one. Highlights:

**New look**
- Interface style setting (Settings → Appearance): the existing Spotify look, or a new Apple Music look with frosted glass, bare rounded artwork, slim pill sliders, a floating mini-player and a full-screen player built around the blurred cover
- Each style has its own default accent (Spotify green / Apple red); the community [Themes](#themes) recolor either style
- Open animations for popups, menus, pages and the player, and a loading screen on start instead of the login form flashing up

**Player**
- Instant skipping: the next song buffers in the background, so Next (and going straight back) starts immediately
- The queue slides up as a sheet from the bottom of the player on desktop and phones; the desktop side panel always shows lyrics, and phones get a full-size lyrics sheet
- Phone gestures: swipe the cover for next/previous, swipe down to close the player, pull down any page to refresh it
- Long song titles scroll instead of being cut off, and the mini-player has previous/next buttons
- Android: the volume slider controls the phone's media volume and follows the volume buttons
- Desktop keyboard shortcuts: Space to play/pause, Ctrl + ← / → for previous/next

**Updates and reliability**
- One-click updates on desktop: new versions download, get verified and install from inside the app, which closes itself cleanly for the installer
- Starting offline goes straight to Downloads instead of an empty Home
- Lyrics retry when the lyrics service is flaky, are remembered for the session, and show a Retry button instead of a false "No lyrics found"
- A "What's new" popup on the first launch after an update
- Fixed the track menu opening while scrolling, queue drag-to-reorder dropping songs in the wrong place, the off-center download spinner, Android's blue tap highlight, and more

## What's new in 1.0.2

- Personal stats (Most Played, On Repeat, Recently Played, the stats page) now sync via your Jellyfin account instead of living in one device's local storage
- A play only counts once a track actually finishes, not just when it starts
- Top Artists now counts each artist on a collab track individually instead of treating "A, B, feat. C" as one distinct artist per lineup
- Connect now properly hands off playback — the sending device stops local audio, and play/pause/skip/seek/volume (desktop, mobile, hardware media keys) all control the connected device until you disconnect or pick something new to play locally
- Connect's device list is now scoped to other Triptych instances only, and has a mobile entry point (it previously lived in a desktop-only part of the player bar)
- Fixed Connect's now-playing display going stale (an HTTP caching issue on repeated session polls)
- Fixed the app reporting itself as "Desktop" to Jellyfin on every platform, and a stale client version number
- Fixed the installer sometimes being unable to close a running instance during an update
- Recently Played is now a single horizontally-scrolling row instead of a grid that could grow several rows tall
- Fixed a couple of broken icon references (the Connect button, the queue drag handle)

## What's new in 1.0.1

- Fixed session getting logged out on transient network/server errors instead of only on an actual expired token
- Sleep timer (stop playback after N minutes, or at the end of the current track)
- Recently played history view, separate from "recently added"
- Keyboard media key support on desktop (play/pause/skip from your keyboard, not just in-app)
- Smart playlists (auto-generated "most played," "on repeat," genre mixes)
- Swipe gestures on Android track lists (swipe to queue / remove)
- Queue drag-to-reorder (drag a queue item to a new position by its handle)
- Dynamic UI accent color pulled from the currently playing album art, Spotify-style (opt-in in Settings)
- Personal listening stats page (top artists/tracks, total listening time), built from local play history
- Built-in 5-band equalizer (desktop)
- Right-click context menu on desktop for tracks and queue items
- Drag-and-drop a track onto a playlist in the sidebar or a playlist card, on desktop
- Spotify Connect-style device handoff, built on Jellyfin's own `/Sessions` API — hand off playback to another device, or let another Jellyfin client cast to Triptych

## Acknowledgements

- [Jellyfin](https://jellyfin.org/) for the media server this app talks to
- [Uicons by Flaticon](https://www.flaticon.com/uicons) for the icon set
- [BlafKing's spicetify-cat-jam-synced](https://github.com/BlafKing/spicetify-cat-jam-synced) for the "Jam on paw level" cat animation

## Legal & Privacy

Triptych is free, open-source, and doesn't run any backend of its own — see [`docs/legal/`](docs/legal/) for the full [Privacy Policy](docs/legal/PRIVACY.md), [Terms of Service](docs/legal/TERMS.md), [Refund Policy](docs/legal/REFUNDS.md), [Cookie & Local Storage Policy](docs/legal/COOKIES.md), [Data Deletion](docs/legal/DATA_DELETION.md), [Third-Party Notices & Licenses](docs/legal/THIRD_PARTY_NOTICES.md), and [Accessibility Statement](docs/legal/ACCESSIBILITY.md). These are also viewable inside the app under **Settings → About → Legal**.

## License

MIT
