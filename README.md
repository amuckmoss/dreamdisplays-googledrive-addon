# DreamDisplays Google Drive Addon Mod (Fabric 1.21.1)

An elite addon mod for [DreamDisplays](https://github.com/arnodoelinger/dreamdisplays) that provides seamless, high-performance, and multi-resolution Google Drive video playback inside Minecraft.

---

## 🚀 Features

- **Flawless Google Drive Playback**:
  - Automatically handles **all** Google Drive video URLs (`drive.google.com/file/d/...`, `/preview`, `/view`, `/open?id=...`, `/uc?id=...`, `drive.usercontent.google.com/download?...`).
  - Solves the large-file download limitation (>25 MB / >100 MB) by automatically bypassing Google Drive's "can't scan file for viruses" HTML confirmation wall and retrieving the authentic binary media stream.
- **Full Quality / Resolution Ladder**:
  - Exposes all video transcode renditions (**1080p, 720p, 480p, 360p**) extracted via Google Drive's streaming infrastructure.
  - Players can dynamically switch playback resolutions in-game without stutter or black screens.
- **Full Timeline Scrubbing & Seeking**:
  - Extracts accurate duration (down to millisecond precision) using ranged ISO-BMFF (MP4, MOV, M4V) `moov`/`mvhd` box parsing and Matroska/WebM EBML headers.
  - Enables the `SeekBar` progress bar with full drag-to-seek scrub capabilities across the entire video.
- **Multiplayer Synchronization & 5-Second Buffer**:
  - Reports video duration immediately via `ReportDuration` packet to the server's authoritative `TimelineManager`.
  - Works with DreamDisplays's 5-second buffer window on `Synced` and `Broadcast` displays so all viewers pre-buffer frames together and begin playout simultaneously.
- **Zero Impact on YouTube & Other Platforms**:
  - Dedicated `GoogleDriveResolver` registered at priority 100 with strict domain isolation.
  - Only activates on Google Drive links. YouTube, Twitch, Vimeo, Kick, and direct streams are completely untouched and run at native performance.

---

## 🛠️ Reverse Engineering Analysis & Root Cause Findings

Through reverse engineering of `dreamdisplays-fabric-1.21.1-1.10.9.jar` and its API, the root causes for Google Drive playback issues were identified:

1. **URL Normalization Trap**:
   `CustomMediaUrls.normalize()` previously rewritten Google Drive share links to `https://drive.usercontent.google.com/download?id=...&export=download&confirm=t`. Because this path ends in `/download` without an extension:
   - `CustomMediaUrls.classify()` returned `UNKNOWN`.
   - `CustomMediaUrls.extensionOf()` returned `null`.
2. **The Large File Virus-Scan Confirmation Wall**:
   For files > 25MB, Google Drive returns an HTTP 200 HTML page ("Google Drive can't scan this file for viruses"). DreamDisplays's `DirectStreamResolver` rejected HTML responses (`probe.isHtml`) and deferred to `YtDlpResolver`. However, `yt-dlp`'s `GoogleDriveIE` did not recognize `drive.usercontent.google.com`, causing `generic` extractor fallback and total playback failure.
3. **Missing Dimensions & Empty Quality Ladder**:
   When direct files did play, `DirectStreamResolver` created a single muxed stream with `width=null, height=null`. As a result, `MediaPlayer.getAvailableQualities()` returned an empty list, disabling resolution switching.
4. **Scrubber Disabled & Desync in Multiplayer**:
   Because `extensionOf()` returned `null`, `DirectMediaDuration.probe()` was unable to parse the container header, returning `0` duration. Consequently, the client's `SeekBar` remained locked (`dur <= 0`), `ReportDuration` was never sent to the server, and multiplayer displays could neither loop nor seek in sync.

---

## 🏗️ Architecture & Solution

This addon implements a 3-tier resolution engine:

```
                  User Pastes Google Drive URL
                               │
                               ▼
                    [GoogleDriveUrlHelper]
                   Extracts Canonical File ID
                               │
                               ▼
                     [GoogleDriveResolver]
                        (Priority 100)
                               │
         ┌─────────────────────┼─────────────────────┐
         ▼                     ▼                     ▼
      [Tier 1]              [Tier 2]              [Tier 3]
 Google Workspace       Direct Download +      yt-dlp Fallback
 Video Playback API    Confirmation Bypass   (Canonical File URL)
 (1080p, 720p, 480p,   + MediaContainerProbe
   360p Transcodes)      (Ranged MP4/MKV)
         │                     │                     │
         └─────────────────────┼─────────────────────┘
                               ▼
                        [ResolvedMedia]
              • Complete Quality Ladder (1080p..360p)
              • Exact Duration (ms)
              • isSeekable = true
              • isLive = false
                               │
                               ▼
                      [DreamDisplays Player]
              • Full SeekBar Scrubbing
              • Seamless Resolution Switching
              • 5-Second Buffer for Multiplayer Sync
```

1. **Tier 1 (Fast Google Workspace Video Playback API)**:
   Queries `https://content-workspacevideo-pa.googleapis.com/v1/drive/media/{fileId}/playback` with `Referer: https://drive.google.com/`. Returns progressive transcode URLs, exact resolutions (1080p, 720p, 480p, 360p), frame rates, and duration in under 200ms.
2. **Tier 2 (Direct Download with Confirmation Bypass & Container Probe)**:
   For raw or newly uploaded files, detects the HTML virus-scan page, extracts `confirm` and `uuid` tokens, and requests the binary video. Probes the container headers via HTTP Range (`Range: bytes=0-131071`) using `MediaContainerProbe` to extract exact timescale, duration, and width/height from ISO-BMFF `moov`/`mvhd`/`tkhd` boxes and Matroska EBML headers.
3. **Tier 3 (Canonical yt-dlp Invocation)**:
   If in-process options require fallback, invokes DreamDisplays's bundled `YtDlp` with the canonical URL `https://drive.google.com/file/d/{id}/view`, allowing yt-dlp's `GoogleDriveIE` extractor to engage.

---

## 📦 Installation & Usage

1. Place both `dreamdisplays-fabric-1.21.1-1.10.9.jar` and `dreamdisplays-gdrive-addon-fabric-1.21.1-1.0.0.jar` into your Minecraft `mods/` directory.
2. Start the game. In logs, you will see:
   ```
   [GDrive Addon] Initializing DreamDisplays Google Drive Addon on client...
   [GDrive Addon] DreamDisplays API is ready. Registering Google Drive Addon and Resolver...
   [GDrive Addon] GoogleDriveResolver successfully registered into DreamDisplays.resolvers (priority 100).
   ```
3. In-game, place a display screen and use:
   ```
   /display video https://drive.google.com/file/d/YOUR_FILE_ID/view?usp=sharing
   ```
   or paste the link into the display UI menu.
4. Enjoy smooth playback with resolution switching, drag-to-seek progress bar, and 5-second pre-buffering in multiplayer!

---

## 🧪 Verification & Tests

The project includes an automated test suite verifying:
- URL recognition across all Google Drive URL variants.
- Strict isolation ensuring non-Google Drive sources (YouTube, Twitch, Vimeo) are ignored.
- ISO-BMFF box parser accuracy on binary payloads.
- JSON response parsing for progressive streams and quality ladders.

Run tests:
```powershell
.\gradlew.bat test
```
Build jar:
```powershell
.\gradlew.bat build
```
The output artifact is generated at:
`build/libs/dreamdisplays-gdrive-addon-fabric-1.21.1-1.0.0.jar`
