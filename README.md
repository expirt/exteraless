<div align="center">

<img src="assets/logo.png" width="112" alt="Telegator">

# Telegator

Open-source Telegram client for Android with an exteraGram-compatible plugin runtime, universal Plugin Catalog, AyuGram privacy features, and built-in Rust `tg-ws-proxy`.

[![Releases](https://img.shields.io/github/v/release/expirt/telegator?include_prereleases&label=release&color=2CA5E0)](https://github.com/expirt/telegator/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

**English** · [Building](BUILDING.md)

</div>

---

Built on **Telegram for Android 13.4.6** (forked from [exteraless](https://github.com/exteraless/exteraless) / [NagramX](https://github.com/risin42/NagramX)).
Package: `com.telegator.app`. Targets 64-bit devices (`arm64-v8a`, `x86_64`) on Android 7.0+.

Download APKs from [GitHub Releases](https://github.com/expirt/telegator/releases) or [GitHub Actions](https://github.com/expirt/telegator/actions). Report bugs or request features in [Issues](https://github.com/expirt/telegator/issues).

## Highlights

**Plugins & Plugin Catalog**
- Python 3.11 runtime (Chaquopy) supporting `.plugin` (exteraGram-compatible), `.elyx`/`.eaf` archives, DEX plugins, and Java method hooks (Xposed API).
- Built-in **Plugin Catalog** with **universal search across all repositories** (matching name, id, author, description, and category):
  - Git repositories (`extera-plugins.json`, `schema: 1`) with `ETag` caching, jsDelivr mirror fallback, and SHA-256 + byte-size verification.
  - Public Telegram channel repositories — browse and install `.plugin`/`.elyx`/`.eaf` files **without joining** the channel.
- Per-plugin permission model, activity log, plugin+settings export/import, crash watchdog, and automatic safe mode.

**Client**
- Built-in **Rust `tg-ws-proxy`** support.
- Appearance and navigation: Monet themes, icon packs, Pill Stack, customizable drawer and tabs, settings search, local backups, and cloud sync.
- Unified Feed tab, Material 3 music player with synced lyrics, mini-player, queue, and high-res cover art.
- Privacy & AyuMoments: Ghost mode, deleted/edited message history with per-chat filters, Bot Privacy isolation, and QR login for other devices.
- Multi-provider AI assistant, offline speech recognition, Nothing Glyph support, sending gallery videos as round video messages, and an in-app GitHub updater.

## Building

Requires JDK 21, Android SDK/NDK, CMake, Rust (`cargo-ndk`), and Python 3.11. See [BUILDING.md](BUILDING.md) for local build setup, ABI flags, signing, and GitHub Actions CI.

## Third-party icon licenses

Built-in icon packs and UI icons are generated from upstream open-source repositories via [`Tools/generate_icon_packs.py`](Tools/generate_icon_packs.py) and [`Tools/icon_packs_manifest.json`](Tools/icon_packs_manifest.json):

- [Solar Icon Set](https://github.com/480-Design/Solar-Icon-Set) by 480 Design ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/))
- [Remix Icon](https://github.com/Remix-Design/RemixIcon) by Remix-Design ([Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0))
- [Material Icons / Symbols](https://github.com/google/material-design-icons) (Apache 2.0)
- [Simple Icons](https://github.com/simple-icons/simple-icons) (CC0 1.0)

## Credits

[exteraless](https://github.com/exteraless/exteraless) · [NotRusted](https://github.com/DMP1337/NotRusted) · [AyuGram](https://github.com/AyuGram/AyuGram4A) · [Cherrygram](https://github.com/arsLan4k1390/Cherrygram) · [exteraGram](https://github.com/exteraSquad/exteraGram) · [Nagram](https://github.com/NextAlone/Nagram) · [NagramX](https://github.com/risin42/NagramX) · [Nekogram](https://github.com/Nekogram/Nekogram) · [OctoGram](https://github.com/OctoGramApp/OctoGram)

## License

Licensed under [GNU GPL v3.0](LICENSE).
