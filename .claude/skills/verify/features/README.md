# Feature maps

One file per area a person can touch. Each file answers the same four questions: what is
in the area, how a user reaches it, how to drive it from adb, and what bites.

Start with `.claude/skills/verify/SKILL.md` for install, IME setup, evidence and cleanup.
These files assume the dictation keyboard is already the current IME.

| File | Covers |
|------|--------|
| `dictation.md` | MIC, VAD standby, streaming, PTT, mute, engine choice |
| `qwerty-and-panels.md` | The 7-tab panel, QWERTY typing, snippets, clipboard, history |
| `voice-commands-and-ai.md` | Voice commands, Improve, next-word prediction |
| `settings-and-keys.md` | Settings screens, API keys, offline models, appearance, signing |

Keep these maps honest. When a panel, tab or setting moves, edit the map in the same
commit. `ship-ready-check` fails on any path in these files that no longer exists, which
is the cheapest way to notice drift.
