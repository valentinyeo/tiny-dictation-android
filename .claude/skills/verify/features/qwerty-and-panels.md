# QWERTY and panels

## Sub-features

- Dictation bar, always visible, MIC centered:
  `app/src/main/res/layout/view_keyboard.xml`. Buttons in order are Chevron, SelectAll,
  Emoji, Space, Language, Backspace, MIC, Enter, Keyboard, History, Improve.
- Tabbed panel, hidden by default, opened with the Keyboard button:
  `app/src/main/res/layout/keyboard_tabbed_panel.xml`
- Seven tabs (`core/src/main/kotlin/com/tinydictation/core/PanelTab.kt`): ABC, 123, Agent,
  Shell, Snip, Clip, Hist. The dictation bar History button opens `PanelTab.HISTORY` (tab 6).
  - ABC: `app/src/main/res/layout/keyboard_qwerty_panel.xml`
  - 123: `app/src/main/res/layout/keyboard_cursor_numpad_panel.xml`
  - Agent: `app/src/main/res/layout/keyboard_claude_panel.xml`
  - Shell: `app/src/main/res/layout/keyboard_shell_panel.xml`
  - Snip: `app/src/main/res/layout/panel_snippets.xml`, backed by
    `app/src/main/java/com/tinydictation/android/snippet/SnippetManager.kt`
  - Clip: `app/src/main/res/layout/panel_clipboard.xml`, backed by
    `app/src/main/java/com/tinydictation/android/history/ClipboardHistoryManager.kt`
  - Hist: `app/src/main/res/layout/panel_history.xml`, backed by
    `app/src/main/java/com/tinydictation/android/history/TranscriptionHistoryManager.kt`
- Emoji panel: `app/src/main/res/layout/panel_emoji.xml`
- Autocorrect and next word: `app/src/main/java/com/tinydictation/android/service/AutocorrectManager.kt`
  (single-character backspace preserves active word tracking across `onUpdateSelection`).
- Everything is Kotlin plus XML views with view binding. There is no Compose in this app.

## How to get to it (user POV)

1. Focus a text field so the keyboard appears.
2. Type on the QWERTY rows. Shift and caps lock are on the left and right shift keys.
3. Tap the Keyboard button in the dictation bar. The panel slides in above the bar.
4. Tap a tab. ABC types letters, 123 gives arrows and a numpad, Agent and Shell give
   command shortcuts, Snip holds your snippets, Clip holds copied text, Hist holds past
   dictations.
5. Tap a snippet, clipboard entry or history line to insert it at the cursor.
6. Tap Keyboard again to close the panel.

## Driving it with adb

```
adb shell uiautomator dump /sdcard/window.xml && adb pull /sdcard/window.xml
adb shell input text "hello"
adb shell input tap <x> <y>
adb logcat -s TinyDictation
```

The dump names the widgets, so confirm `btnKeyboard`, `keyboardTabbedPanel`, `tabABC`,
`tabNumpad`, `tabClaude`, `tabShell`, `tabSnippets`, `tabClipboard` and `tabHistory` are
present and clickable before you start tapping blind.

## Gotchas

- Never add a fixed-height view to `keyboard_qwerty_panel.xml`. The key rows split
  remaining height with `layout_weight="1"`, so any new row shrinks every key. Overlay the
  existing prediction strip instead.
- Never let the MIC drift off center in the bar. `scrollDictationBarToDefault()` in
  `app/src/main/java/com/tinydictation/android/service/keyboard/DictationBarController.kt`
  (invoked from `DictationKeyboardService.kt`) centers it, and the scroll offset must stay
  centered after rotation.
- Exact sizes, colors and spacings are listed in `KEYBOARD_CONFIG.md`. Update that file in
  the same commit as any visual change.
- The 123 panel is cursor keys plus numpad, not a second QWERTY.
- The Agent and Shell panels insert text, they do not run anything on the phone.
