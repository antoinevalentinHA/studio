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
| STUdio | visually | all generations | nothing, with the archives that include Java |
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
| Conversions that never end | They end, with a reason |

Decisions
---------

* **Vert.x, React 16 and the Node 12 toolchain stay for now.** They are old, and the frontend toolchain
  has known vulnerabilities. It runs at build time only, and the server listens to this computer alone. A
  rewrite would freeze everything else for months, on code whose diagram editor has almost no tests. It comes
  after those tests, not before.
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

* **How recent firmware behaves.** Field sessions cover two devices. *Hypothesis*: what is written for V3
  is read by all current versions.
* **What a device does with an interrupted write.** No claim is made about power loss.
* **Whether the partition fallback suffices on a real Mac.** *Hypothesis*, supported by the disk image.
* **How usable the application is with a screen reader.** The library was checked with a keyboard. The
  diagram editor still needs a mouse.

Next
----

In order of value to users:

1. **Field sessions with the next version**, on both generations: transfer, interruption on purpose, device
   check, and Apple Silicon. A release that is no longer a pre-release depends on it.
2. **A copy of the index on the computer** before each change. The list of packs exists nowhere else.
3. **Refreshing the list of official packs.** It is downloaded once and never again, so newer packs have no name.
4. **Tests for the editor**: open, change, save, reopen, compare. Then the frontend toolchain, then React.
5. **The editor without a mouse**, starting with a list view of the diagram.
6. **More languages.** A test already checks that translations are complete. It takes a native speaker to
   review each one.
7. **Signed archives**, if someone can pay for the certificates.
