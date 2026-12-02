# Contributing

- Keep the rule: real Linux/Android command names first; new commands only where none exist.
- Every command needs `summary` and `help` (they become `--help` and the man page) and `complete()` for Tab.
- Return an exit status (0 = success) and print errors with `ctx.err` so `&&` / `||` work.
- Anything that needs a permission must say which tier it is (direct, one-time grant, helper, Android page) and fail with a clear message, never silently.
- Shell logic goes in `core/` with a unit test.
