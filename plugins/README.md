# Prism+ Companion Plugins (Split-Ready Monorepo)

This directory hosts standalone companion plugin APKs built in Phases 4–5:

- `latex/` — Tectonic LaTeX-to-PDF compiler (`com.techflyers.prism.plugin.latex{,.play,.fdroid}`)
- `magick/` — ImageMagick image decoder/editor (`com.techflyers.prism.plugin.magick{,.play,.fdroid}`)
- `vlc/` — LibVLC companion media player (`com.techflyers.prism.plugin.vlc{,.play,.fdroid}`)
- `office/` — LibreOffice-Lite converter service (`com.techflyers.prism.plugin.office{,.play,.fdroid}`)

## Isolation Rules

1. **No relative imports into `:app`**. Plugins depend only on `:plugin-api` (or the published `com.techflyers.prism:plugin-api:<version>` artifact when `-PusePublishedPluginApi=true`).
2. **IPC only**: AIDL/Binder `Service`, `Messenger`, or explicit `Intent`s. Never call `createPackageContext(..., CONTEXT_INCLUDE_CODE)`, `DexClassLoader`, or `System.load()` across APKs.
3. **`ParcelFileDescriptor` data plane**: never pass raw filesystem paths across UIDs.
4. **Minimal permissions**: parser plugins (`latex`, `magick`, `office`) declare no storage permissions and no `INTERNET` (unless explicitly approved for package bundle fetching).
5. **Mutual certificate verification**: every plugin verifies calling host UIDs via `PluginTrustVerifier.verifyCallingUid(...)` and the host verifies plugins before binding via `PluginTrustVerifier.verifyPackage(...)`.

## Splitting a Plugin Into Its Own Repository

```bash
git subtree split --prefix=plugins/magick -b plugin-magick
```

Then configure `-PusePublishedPluginApi=true -PpluginApiVersion=<version>` in the extracted repository's Gradle build.
