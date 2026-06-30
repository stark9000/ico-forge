# ico-forge

A lightweight Java 8 Swing tool for creating and inspecting Windows `.ico` files — convert PNGs into multi-resolution icons, and preview every embedded size with one click. No external libraries, no build tooling required: it's a single `.java` file you can compile and run anywhere a JRE is installed.

---

## Features

**PNG → ICO tab**
- Pick a PNG with a file chooser and see it previewed before converting.
- Choose any combination of standard icon sizes — 16, 24, 32, 48, 64, 128, 256px.
- Saves a single multi-resolution `.ico` file with all chosen sizes embedded.
- Detects existing files on save and lets you **Overwrite**, **Auto-rename** (`name (1).ico`, `name (2).ico`, …), or **Cancel**.
- Remembers the last folder you opened or saved to, across sessions.

**ICO Viewer tab**
- Open any `.ico` file — including ones made by other tools, not just this one.
- Decodes and displays *every* embedded resolution side by side, each on a transparency checkerboard so you can actually see alpha channels at a glance.
- Shows per-image format (`PNG` or `N-bit BMP`), dimensions, and byte size.
- Shows a summary line: total embedded images, how many decoded successfully, and overall file size.

---

## Screenshots

> _Add a screenshot of each tab here, e.g._
> `docs/converter-tab.png` · `docs/viewer-tab.png`

---

## Requirements

- Java 8 or later (JRE is enough to run; JDK to compile).
- No external dependencies — pure `java.awt` / `javax.swing` / `javax.imageio`.

## Getting started

```bash
# Compile
javac PngToIcoConverter.java

# Run
java PngToIcoConverter
```

That's it — no Maven/Gradle, no jar packaging required for local use.

---

## How it works

### Writing ICO files
Java has no built-in ICO encoder. Rather than hand-rolling classic BMP-in-ICO entries (which need raw DIB pixel arrays and AND transparency masks), each chosen size is stored as a **PNG-compressed image inside the ICO container** — the format Windows has supported natively since Vista. It's simpler to generate correctly and renders fine in Explorer, the taskbar, and shortcuts.

### Reading ICO files
To support inspecting *any* `.ico` file — not just ones this tool produced — the viewer parses the `ICONDIR` header and each `ICONDIRENTRY` by hand, then decodes each embedded image one of two ways:

- **PNG entries** (detected via the PNG file signature) are decoded directly with `ImageIO`.
- **Classic DIB/BMP entries** are decoded manually, since `ImageIO`'s built-in BMP reader doesn't understand the doubled-height layout or the 1-bit AND transparency mask that legacy ICO entries use. The custom decoder supports 1/4/8/24/32 bpp, uncompressed (`BI_RGB`) images — which covers essentially all real-world icon files — and correctly reconstructs transparency from either the alpha channel (32bpp) or the AND mask (everything else).

Entries that can't be decoded (unsupported compression, corrupt data, etc.) show a clear error placeholder instead of crashing the whole load.

---

## Project structure

```
PngToIcoConverter.java   # entire application — UI, ICO read/write, DIB decoder
```

Everything lives in one file by design, organized into clearly separated sections:

| Section | Responsibility |
|---|---|
| `ConverterPanel` | PNG → ICO tab: file chooser, preview, size selection, save/overwrite logic |
| `IcoViewerPanel` | ICO Viewer tab: open dialog, summary, grid of decoded entries |
| `CheckerPreview` | Custom-painted transparency checkerboard behind each preview image |
| `parseIco` / `decodeDib` | Low-level `.ico` binary format reader |
| `writeIco` | Low-level `.ico` binary format writer |
| `LastDir` | Persists the last-used folder via `java.util.prefs.Preferences` |

---

## Known limitations

- Only uncompressed (`BI_RGB`) BMP/DIB entries are supported when reading legacy ICO files. Compressed DIB variants are rare in practice but will show as a decode error if encountered.
- Cursor files (`.cur`) are not supported — only icon files (`.ico`).
- Output `.ico` files always use PNG-embedded entries; there's currently no option to write classic BMP-in-ICO entries for compatibility with pre-Vista tooling.

---

## License

MIT — free to use, modify, and distribute, including commercially. See the LICENSE file for the full text.
