State of the project
====================

Written in December 2026. What is stated here was checked, unless it is marked as a **hypothesis**.

What STUdio is for
------------------

Two things that no other maintained tool found offers together: **drawing an interactive pack** in a
visual editor, and **putting it on the device**. The rest serves that.

Upstream set that direction in 2020, and it still holds. This fork added a second one: being
**trustworthy with the device**. A card holds packs that a family paid for or spent evenings making, so
a tool that writes to it must fail cleanly and say what happened.

Compared with others
--------------------

| | Edits interactive packs | Transfers | Needs |
|---|---|---|---|
| STUdio | visually | all generations by design; tried here on firmware 3.3 only | nothing, with the archives that include Java |
| [Lunii.QT](https://github.com/o-daneel/Lunii.QT) | no | yes; reorders and recovers lost stories, also handles Flam | nothing |
| [kairoh/studio](https://github.com/kairoh/studio) | visually | yes | nothing; no activity since April 2024 |
| [studio-pack-generator](https://github.com/jersou/studio-pack-generator) | from folders or a feed | no: produces a pack for STUdio | nothing |
| [Moiki](https://moiki.fr/) | visually, online | no: exports for STUdio | a browser |

What follows: do not try to outdo Lunii.QT at managing official content. Be the best place to create a
pack, a safe place to transfer it, and stay compatible with the tools that produce packs.

What people ran into
--------------------

From the issues opened upstream, where most of the users are, grouped by what this fork did about them:

| Problem | Now |
|---|---|
| Java missing or too old, launcher that does nothing | Archives with Java; the script says what is wrong |
| Apple Silicon | Detection without USB. Checked by CI with a disk image, not with a device |
| Unusable without a connection | Nothing is loaded from elsewhere |
| Port 8080 taken | `studio.port` |
| Slow library | Metadata read once: 100 packs in 0.06 s instead of 6 |
| Failed transfers | Cleaned up and explained. What remains when the device is unplugged can be moved away |
| Lost list of packs | Copies are kept on the computer, and a damaged list can be restored from the page |
| Conversions that never end | They end, with a reason |

Decisions
---------

* **The frontend is brought up to date in steps, tests first.** What the editor does was pinned by tests, then
  the build tools moved to Node 24. Vert.x 3 and React 16 stay for now: the version in use of the diagram library asks
  for React 16. A rewrite would freeze everything else for months.
* **Nothing of unknown origin is destroyed.** An unexpected folder or index on the card stops the
  operation. It can then be moved to the computer, on request.
* **The index is never replaced by a non-atomic copy**, even where the atomic move is not supported.
* **The server listens to this computer only.** Making it reachable from elsewhere would need
  authentication.
* **Archives and scripts, not installers.** Installers need signing certificates, and an application
  without a window needs a visible way to be closed.
* **No description of how to read official V3 packs.** STUdio transfers what its user makes.

What is not known
-----------------

* **How other firmware behaves.** Field sessions cover two devices, both with firmware 3.3, which is the V3
  generation. Nothing was tried with firmware 1.x or 2.x: what is known of them comes from upstream.
* **What a device does with an interrupted write.** No claim is made about power loss.
* **Whether the partition fallback suffices on a real Mac.** *Hypothesis*, supported by the disk image.
* **How usable the application is with a screen reader.** Everything was checked with a keyboard, and nothing
  with a screen reader.

Next
----

In order of value to users:

1. **Field sessions with the next version**: transfer, interruption on purpose, device check, restoring the
   list, Apple Silicon, and a device of the V2 generation. A release that is no longer a pre-release depends
   on it.
2. **A diagram library that is maintained**, then React. The tests of the editor are what allows it.
3. **A build tool that is maintained**: the present one, `react-scripts`, no longer is.
4. **More languages.** A test already checks that translations are complete. It takes a native speaker to
   review each one.
5. **Signed archives**, if someone can pay for the certificates.
