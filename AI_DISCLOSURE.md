# AI Disclosure

Just Enough Oritech is designed and maintained by NiceClown, with AI coding assistants used heavily during development. This page explains what used AI and what did not, so players and modpack authors know upfront.

## What Used AI

- **Java code and automated tests:** Most of the mod's Java code and its JUnit 5 test suite (170+ tests) were written and refactored with AI coding assistants based on NiceClown's specs and playtest feedback.
- **In-game textures (script-generated, not image-gen):** The mod ships five 16x16 PNG textures in total: four faces for the Reactor 3D Printer (`reactor_printer_front/side/top/bottom.png`) and one item icon for the Reactor Blueprint (`reactor_blueprint.png`). These were drawn with AI-assisted pixel-art scripts to match vanilla and Oritech's industrial style (no AI image generator was used).
- **Text and localization:** In-game strings (`en_us.json`, `ru_ru.json`) and docs (README and changelogs) were drafted with AI assistance. NiceClown verifies technical accuracy and edits the Russian localization as a native speaker.
- **YouTube walkthrough thumbnail:** The poster image for the 1.0.1 YouTube video (`docs/media/youtube-poster-101.jpg`, not shipped inside the mod JAR) uses an AI-generated background composited with the mod's pixel-art logo.

## What Did Not Use AI

- **GUI screens and 3D models:** Every GUI panel and widget is drawn directly in Java code (`OritechTheme`, `OritechButton`) matching Oritech's palette. All 3D previews and world ghost projections render Oritech's own block models. No AI-generated images are shipped inside the mod JAR.
- **Audio:** The mod JAR ships no custom sound files; in-game actions use vanilla Minecraft sound events. The ambient track in the 1.0.1 YouTube walkthrough was synthesized with a Python script (no AI music generator).
- **Screenshots and gameplay GIFs:** All screenshots and GIFs in `docs/media/` and the gameplay footage in the walkthrough video were recorded live in Minecraft.
- **Runtime mod logic:** The mod makes no external network calls and includes no AI or LLM code at runtime. The Auto Layout planner is a local bounded heuristic search running against Oritech's server config.

## Author's Role

NiceClown directs what the mod does and tests how it plays: feature design, UI ergonomics, live testing against standalone Oritech (`exp12` and `exp14`), ATM11, and FTB Evolution 2, reproducing bugs, and signing off on each release.

Just Enough Oritech is open source under the [MIT License](LICENSE). NiceClown takes responsibility for the code and ongoing maintenance.
