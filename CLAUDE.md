# CLAUDE.md - Tiny Dictation Android

Read `AGENTS.md`. It is the single source of truth for this repo: lane, build rules,
packages, CI commands, verification skills and the shipping checklist.

The rules that get broken most, kept here:

1. Do not shrink the QWERTY key rows. They divide remaining height with `layout_weight="1"`
   in `app/src/main/res/layout/keyboard_qwerty_panel.xml`, so a new fixed-height element
   steals key height. Overlay an existing strip instead.
2. Keep the MIC button centered in the dictation bar in
   `app/src/main/res/layout/view_keyboard.xml`, and keep the bar scrolled to it on open.
3. Never run Gradle or an Android build on the VPS. `.github/workflows/ci.yml` runs detekt,
   unit tests, lint and both builds on `ubuntu-latest`; `.github/workflows/release.yml`
   ships releases.
4. Never add a code comment. `tools/strip-comments.mjs --check` fails CI.
