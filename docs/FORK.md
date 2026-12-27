What this fork changes
======================

[STUdio](https://github.com/marian-m12l/studio) was created by
[@marian-m12l](https://github.com/marian-m12l). This fork started from its last state, in August 2026,
and is maintained independently. The changes below are grouped by area; `git log` has the detail, and
[TESTING.md](../TESTING.md) says what is covered by a test.

**Web server**

- The frontend no longer names a host or a port. Every call was written against
  `http://localhost:8080`, in twenty places; they are relative now, so the UI addresses whatever
  origin served it. The event bus is the exception — sockjs-client rejects a URL with no host and
  no protocol — so it derives an absolute URL from the page's own origin.
- It answers the origin it serves, and no other page open on the same computer.
- Requests to GitHub are bounded in time, and what they bring is cleaned before it is displayed.

**Device and transport**

- The partition search waits for the OS to mount the device instead of giving up after ten seconds,
  and an unplug cancels a search in flight.
- A dropped monitoring channel is no longer reported as a failed transfer.
- The libusb context has a single owner, with an idempotent init and shutdown, and the detection
  workers survive transient failures instead of dying silently.
- File handles are released on every path out, not only the nominal one.

**Pack index and filesystem**

- A `.pi` whose length is not a whole number of 16-byte records is rejected rather than turned into
  a fabricated pack UUID.
- An index entry whose content is missing no longer makes the whole device unreadable; the other
  packs stay listable.
- The free-space precheck is `long` end to end and counts what the transfer is known to add — cipher
  padding, the boot file, the index growth and its temporary copy — instead of summing source sizes
  and truncating to an `int`.
- The temporary `.pi.new` is created exclusively, removed again on a controlled failure, and a
  pre-existing one is refused rather than overwritten.
- The temporary is synchronised, then installed with a single `Files.move(ATOMIC_MOVE)`, so the index
  is no longer written through in place. If the atomic move is unsupported the operation fails —
  there is deliberately no fallback to the previous non-atomic copy.
- An upload creates its `.content` folder exclusively. A folder already at that name is **refused,
  never written into and never emptied**: it may be the residue of an interrupted upload, of a delete
  that could not finish, or of another tool, and nothing can tell which. The refusal reads nothing,
  writes nothing and removes nothing.

**Library and conversions**

- A converted file is no longer sent to the device merely because it is the most recent one present.
  When the library holds both something the device can read and something that could be converted
  into it, STUdio asks which one you mean — unless it can prove they correspond.
- New conversions record what they were made from. Before reusing one, STUdio re-reads both the
  source and the converted file and compares them against what it recorded: only a match transfers
  without asking. A difference, or anything it cannot establish, asks.
- Conversions made before this existed carry no such record, so they are never assumed to match. They
  ask, once, and re-converting produces one that no longer will.

**Testing**

- A CI workflow running the Java suite on Linux and Windows, plus the JavaScript suite.
- Characterization and specification tests covering the metadata, index, detection and write paths.
- A FAT32 suite, run by its own workflow on a virtual disk.
- Five documented sessions of real device operations, on two devices — see [FIELD-VALIDATION.md](../FIELD-VALIDATION.md).

**Installation and daily use**

- The launcher scripts work from any folder, say what is missing, and come with a Java where the
  archive has one. A second launch opens the first one instead of failing.
- Everything the page needs is served by STUdio itself: it works offline.
- A device can be detected by the volume it mounts, where USB is not available.
- Sending, copying and ordering packs no longer require a mouse, and neither does the editor.
- The list of packs of a device scrolls while a pack is dragged, so every place can be reached.
- Several versions of a story can stay in the library. The current one is sent, and an older one only
  after a question.
- A zip of a pack folder can be added to the library.
- The names of the official packs are refreshed.

**Editor**

- Opening a pack and saving it gives the same pack back, for the cases that lost something: a home
  transition, a story node, a version that is not a number. What the editor does is pinned by tests.
- Clearing the diagram asks first, and an upload that fails says so.

**Failures**

- A transfer that fails removes what it had written, and the page says why it failed.
- What the device holds and its index does not account for is shown, and can be moved to the
  computer. It is never just deleted.
- The index of a device is copied to the computer around each change, and a damaged one can be restored.
- A payload that cannot be read, a storage that is full or an error in the page no longer blank it.
- A conversion always ends, with a result or a reason. The metadata database is written atomically,
  and a damaged one is set aside instead of preventing STUdio from starting.

## Limitations

- **No crash-safety is claimed or proven.** The improvements above concern ordinary failures —
  errors returned by the filesystem — not power loss or physical removal mid-write.
- `force()` asks the operating system to push a file to the card. It is not evidence that the bytes
  reached the flash: the card's controller may acknowledge earlier, and nothing here can observe it.
- `ATOMIC_MOVE` is atomic with respect to the filesystem. It is not a guarantee about power loss.
- FAT32, which is what a device uses, has no journal.
- The FAT corruption incident recorded in `FIELD-VALIDATION.md` is a **forensic hypothesis**, not a
  demonstrated cause. Nothing in this repository establishes what caused it.

## Relationship to upstream

Based on STUdio by [@marian-m12l](https://github.com/marian-m12l), whose reverse-engineering work
this exists on top of. Licence, attribution and disclaimers are unchanged. The
fork can be rebased on upstream if it becomes active again; until then the changes above are
maintained here.

## Who made this

STUdio is the work of [@marian-m12l](https://github.com/marian-m12l), and of the people who contributed to
it upstream: Alexandre M, ilLuniinati, efeanor, Romain Heller, Florent, g4m4, albang,
abdesmok, Simon Perdrisat, Mathieu Ghennassia, Ludovic, Jerem, HTeuMeuLeu, Guillaume Lederrey,
Frederic Ye, Amor Grid and Alexandre MAINDRON, under the names their commits carry.

This fork is maintained by [@antoinevalentinHA](https://github.com/antoinevalentinHA), who did the
sessions on real devices.

[@lgnap](https://github.com/lgnap) contributes to it. Some of these commits carry the name Claude Tuxedo:

| | |
|---|---|
| A frontend that does not name its own address | PR 43, adapted from kairoh's fork, see below |
| One conversion path instead of six copies | PR 47 |
| Tests of the pack formats and of the ciphers, on which everything here rests | PR 48, 65 |
| Files closed even when an exception interrupts them | PR 56 |
| Gson brought up to date | PR 64 |
| Reordering packs beyond what fits on the screen, tried on a real device | PR 54 |
| Answering only the origin that is served; requests to GitHub that cannot hang | PR 55, 57 |
| Everything that is displayed as HTML is cleaned first | PR 58 |
| Several versions of a story, and the current one sent | PR 60 |
| Updates of the CI actions; a page that survives errors | PR 62, 63 |
| Coverage, and the rules for contributing | PR 66 |
| Adding the zip of a pack folder | PR 67 |

Part of the code was written with AI assistants, under the review of the maintainer. The commits say
which.

## Code from other forks

Parts of this fork come from other people's forks rather than from upstream. They are listed here
because the licence alone does not say who did the work.

**A frontend that does not name its own address** — from [@kairoh](https://github.com/kairoh)'s
fork, commit
[`74f53cc`](https://github.com/kairoh/studio/commit/74f53cc57b70734e015f0cd31f036ca57ff3ea47)
("Configurable listen host and port", 2 April 2022), which predates that fork's move to Quarkus and
so applied to the same Vert.x code this fork still runs. Taken from it: serving the whole web UI
from relative URLs, so the frontend stops hard-coding the address it is served from. Not taken from
it: making the listen address configurable, which this fork deliberately does not do — see
`MainVerticle.listenHost()` for why — nor binding to the loopback, which that commit does not do
either, since it keeps `listen(port)`. Both projects are MPL-2.0.
