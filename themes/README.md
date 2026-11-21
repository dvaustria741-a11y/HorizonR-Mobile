# Launcher theme packs

The launcher downloads these on demand (Settings > Themes). They are not part of the APK.

- `catalog.json` lists the themes: id, name, four colours, pack name, thumbnail name, size and SHA-256.
- `<id>.zip` holds `theme.json`, `wall.jpg`, `hero.jpg`, `portrait.jpg`, `hero.mp4`, `portrait.mp4`.
- `<id>-thumb.jpg` is the card preview shown before the pack is downloaded.

The app reads them from `HzThemeStore.BASE_URL` (a raw.githubusercontent.com path on this branch).
Change that constant if the folder moves to another branch or host, and regenerate `sha256`/`size` whenever a pack changes.
