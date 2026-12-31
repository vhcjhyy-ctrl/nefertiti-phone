# NOTICE — نفرتيتي Phone (modified PhoneDive)

This repository is a modified copy of **PhoneDive** (https://github.com/tamtom/phonedive),
Copyright (C) 2026 **Omar Altamimi** (https://omartamimi.com), licensed under the
**GNU GPLv3 with Section 7(b) attribution terms** (see `LICENSE` and `NOTICE.md`).

Modifications, 31 December 2026, for Ahmed Mohamed:

- App name, launcher icon, accessibility-service label and the "ask" shortcut renamed to «نفرتيتي».
- New first-party AI provider `nefertiti` (`android/app/src/main/java/app/phonedive/Nefertiti.kt`)
  that sends each turn to «نفرتيتي»'s own gateway instead of a third-party model:
  `POST /api/login`, `POST /api/chat`, `GET /api/poll`. The access code is stored in the app's
  Keystore-encrypted secret store.
- The default application id is `app.nefertiti.phone`.

Everything the licence requires is kept: the in-app About screen still credits Omar Altamimi and
links https://github.com/tamtom/phonedive, `LICENSE` and `NOTICE.md` are unchanged, and this
modified source is published in this repository under GPLv3.

The original project, its documentation and its iOS side are unmodified apart from the items above.
