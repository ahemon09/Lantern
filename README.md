# Lantern

A minimal open source Android video player with GitHub-hosted plugins and P2P streaming.

## Build

- **GitHub:** push this folder to a repository. The `build` workflow produces the APK as an artifact.
- **Android Studio:** open the folder. Use JDK 17 and Gradle 8.11.1.
- **Core tests:** `gradle :core:check`

## Repositories and plugins

Add `owner/repo` (or `owner/repo@tag`) in Settings. The repository needs `plugins.json` at its root:

```json
{ "schema": 1, "name": "My repo", "plugins": ["films.json"] }
```

Each plugin is a JSON file:

```json
{
  "id": "films", "name": "Films", "version": 1,
  "items": [{
    "id": "one", "title": "Title", "url": "https://… or magnet:?xt=urn:btih:…",
    "description": "", "poster": "poster.jpg", "fileIndex": 0,
    "subtitles": [{ "url": "en.vtt", "lang": "en", "label": "English" }]
  }]
}
```

`id`, `title`, `url` (and `name` on a plugin) are required. Relative links resolve against the plugin file.
To try it, push the contents of `sample-repo/` to the root of a new public repository.

Plugins are data only. No code from a repository is ever executed, and only `https` and `magnet` links are accepted.

## Layout

- `core/` plugin loading, validation and torrent piece math (no Android)
- `app/` UI, player, downloads, torrent engine

## Use

Only stream or share content you have the right to. BitTorrent exposes your IP address to other peers.

## License

MIT. See `LICENSE`.
