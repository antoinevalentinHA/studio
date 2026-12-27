# Testing

There are two suites: the Java one, run by Maven, and the web UI one, run by yarn. They are
independent and are reported by separate CI jobs.

## Running the Java tests

```
mvn -Dskip.installnodeyarn=true -Dskip.yarn=true test
```

The two `skip` properties bypass the frontend goals, which download Node 12 and run `yarn install`.
They cost the Java suite no coverage — the JavaScript tests are run separately, see below — while
saving roughly two and a half minutes per run and removing a dependency on the npm registry. Every
Java module, `web-ui` included, is still compiled. Dropping the properties runs the full build,
frontend bundle included.

## Running the web UI tests

```
cd web-ui/javascript
yarn install --frozen-lockfile
yarn test --watchAll=false
```

`--frozen-lockfile` turns an out-of-date `yarn.lock` into a failure rather than a silent rewrite of a
tracked file.

## CI

`.github/workflows/ci.yml` runs on every pull request and on pushes to `master`, and reports three
jobs:

| Job | Platform | What it runs |
| --- | --- | --- |
| `Tests (ubuntu-latest)` | Linux | the Maven command above |
| `Tests (windows-latest)` | Windows | the same command — several behaviours under test are Windows-specific |
| `Web UI tests` | Linux | `yarn install --frozen-lockfile` then `yarn test` |

The `Tests` jobs then build the distribution archive and start it with
`.github/scripts/smoke-test-dist.sh`: unzipped in a folder whose name contains spaces, through the
platform's own launcher script, twice. Nothing else exercises those scripts. The same command works
locally on Linux, macOS and Git Bash, and never touches the `.studio` folder of the person running it.

Each job also runs `git diff --exit-code`, so a build that dirties a tracked file fails.

`.github/workflows/maven.yml` is unchanged from upstream and keeps doing what it did: packaging and
publishing a nightly artifact from `master`. Since `package` invokes `test`, it now runs the Java
suite too.

## What these tests are, and what they are not

The suite holds two kinds of test, and telling them apart matters.

**Characterization tests** pin what the code does today so that a later change is visible. They were
written before any behaviour was modified, and several of them assert things that are wrong — a
truncated `.md` reporting firmware `0.0`, for one. Those are marked `KNOWN GAP` in their display name
and explained in a comment. A `KNOWN GAP` test passing does not mean the behaviour is acceptable. It
means the behaviour is known, and that the day someone fixes it the test will fail and force a
deliberate decision.

**Specification tests** state what the code must do. They came later, as each defect was fixed, and
they are what the hardening work is held to.

Tests move from the first category to the second when a behaviour is corrected, never silently: the
old test goes red, the change is deliberate, and the assertions are inverted on the same fixture.
That has happened for the `.md` stream that stayed open on failure paths, for the truncated `.pi`
that produced a fabricated pack, for the free-space estimate that truncated to an `int`, for the
`.pi.new` left behind by a failed rewrite, and for the retry cases in W5. Whole classes written after
the fact — `ReadPathHardeningTest`, `PackTransferSizeEstimatorTest`, `PackIndexTemporaryFileTest`,
`PackIndexInstallationTest`, `UploadDestinationOwnershipTest` — are specifications from the start.

`WritePathCharacterizationTest` and `Fat32WritePathCharacterizationTest` now hold both: most of their
cases still record behaviour that has not been changed, a few have been converted. The individual
tests say which they are.

Nothing here touches a device. Fixtures are synthesised in code; no device data is committed.

## Current counts

| Suite | Tests |
| --- | --- |
| Java, standard | **315**, 14 skipped — the opt-in FAT32 classes, and two link cases each of which only one platform can set up. A third conditional case, the non-loopback binding check, skips only on a machine with no routable address |
| Java, with `-Dstudio.test.fat32.root=<volume>` | last measured at **172** before the C6d-5 additions; not re-measured since, because it needs the volume mounted |
| JavaScript | **57** |

The `agent` module is untested. It is a Java
agent (`-javaagent`) that instruments the official Luniistore application with Byte Buddy —
`HttpURLConnection` and one of Luniistore's own DTO classes — to let it show unofficial packs. Its
behaviour only exists inside a process this project does not ship, against classes whose names and
shapes belong to a third party. A test would either mock those classes into meaninglessness or
require the Luniistore installed; neither establishes anything. Nobody checks it by hand either, so
whether it still works against the current Luniistore is not known.

On Linux the Java totals are the same with a higher skip count, because the Windows-only cases are
skipped rather than absent.

## Coverage measurement

JaCoCo runs during `mvn test` and writes one report per module under `target/site/jacoco/`
(`index.html` for reading, `jacoco.csv` for scripting); CI uploads them as the `jacoco-reports-<os>`
artifact. There is no threshold. The first measurement, Linux, standard suite, no FAT32 volume:

| Module | Lines covered |
| --- | --- |
| `core` | 31 % |
| `driver` | 46 % |
| `metadata` | 31 % |
| `web-ui` | 40 % |
| `agent` | — (no tests, see above) |

These are low and uneven, which is what the counts above could not show. The FAT32 suite and the
Windows-only cases add to `driver` on the platforms that run them. The numbers are here to be
compared against, not to be met.

## Coverage map

Not exhaustive — it lists what is covered, not what ought to be. Cases marked Windows-only are
skipped on Linux rather than absent, so the two platforms report the same total with different skip
counts.

| Area | Test class | Notes |
| --- | --- | --- |
| Endianness helpers used for the V3 AES key | `BytesUtilsCharacterizationTest` | core module |
| What a raw binary pack keeps across a write and a read back, and what it does not | `BinaryPackRoundTripTest` | `core` module; specifications and characterization together. The `KNOWN GAP` cases are the pack uuid, asset names, sector padding, and an option pointing at the first stage node |
| The same for the archive format, where the two differ | `ArchivePackRoundTripTest` | `core` module; asset bytes and option lists survive here but the pack uuid does not, for the same reason |
| The same for the FS format — the one that goes onto the card | `FsPackRoundTripTest` | `core` module; specifications and characterization together. Assets are made with the project's own converters, since the writer refuses anything but a 320×240 RLE bitmap and a mono MP3. The `KNOWN GAP` cases are the pack uuid (the writer names the folder by its last eight hex digits and the reader takes the folder name), the node uuids (no room in the 44-byte record; invented on read) and a missing audio (a silent placeholder comes back). Also pins the on-disk layout verified against a device in `FORMATS.md` §5–6 |
| FS bitmaps: written, read back, fitted to the screen | `ImageConversionTest` | `core` module; **specifications** — pixel for pixel. The decoder was checked once against ffmpeg's |
| What the client is told about a conversion, and a library on another drive | `LibraryConversionRouteTest` | `web-ui` module; **specifications** — real HTTP server. The other-drive case needs `/dev/shm` and is skipped elsewhere |
| Packs synthesised in code for both of the above | `PackFixtures` | `core` module; support only, asserts nothing. No device data, no third-party content |
| The XXTEA round trip, its boundaries, and a fixed vector | `XXTEACipherTest` | `core` module; **specifications** — every ciphered device transfer goes through this and nothing exercised it. One `KNOWN GAP`: a one-word block passes through in clear |
| UUID → `.content` folder name | `PackFolderNamingCharacterizationTest` | includes the driver/core duplication cross-check |
| V2 and V3 transfer ciphering, file selection | `CipherUtilsCharacterizationTest` | |
| `.md` parsing, version dispatch, key derivation, stream lifecycle | `DeviceMetadataCharacterizationTest` | 4 handle-lifecycle cases are Windows-only |
| `.pi` parsing | `PackIndexCharacterizationTest` | the malformed-index cases are specifications, not characterization |
| `.pi` framing, orphan index entries, stream ownership on reads | `ReadPathHardeningTest` | **specifications**, not characterization: what the read path must guarantee |
| Write path: index rewrite, upload ordering, retry, delete ordering, free-space estimate | `WritePathCharacterizationTest` | mostly characterization, a few converted specifications — W5 (retry) and parts of W3 and W7 are now specifications; runs on the runner's temporary directory, NTFS on Windows; 5 cases Windows-only |
| A pre-existing `.content/<pack>` is refused, never merged into | `UploadDestinationOwnershipTest` | **specifications** — the general ownership rule, on a folder planted by hand |
| What a failed transfer leaves behind, in both directions | `FailedTransferCleanupTest` | **specifications** — the operation removes the folder it created itself, and only that one; one symbolic-link case is skipped on Windows |
| What a transfer may not do: succeed with an incomplete pack, list content that was not flushed, act on another card than the one it started on | `TransferIntegrityTest` | **specifications**, on an ordinary folder — what a FAT32 card does when power goes is out of reach; the device swap needs `mkfifo`, so it is skipped on Windows |
| Following a transfer to its end, whatever happens to the connection | `src/services/transfer.test.js` | **specifications** |
| Folders under `.content` that `.pi` does not reference | `UnreferencedPackFolderTest` | **specifications** — read-only: reporting one must leave the index, the folders and the listing untouched, and says nothing about where they came from |
| The check of a device, and moving a leftover onto the computer | `PartitionCheckTest` | **specifications** — copied, compared, then removed; only what the check finds, never a pack in use nor a transfer in progress |
| What the page offers when the index and the content disagree, and when the index itself is damaged | `src/components/DeviceCheck.test.js` | **specifications** |
| Same, on FAT32, plus what a pack costs in allocated space | `Fat32WritePathCharacterizationTest` | opt-in, see below |
| What the free-space precheck must count | `PackTransferSizeEstimatorTest` | **specifications** — a conservative bound on logical bytes, explicitly not on allocated space |
| `.pi.new` ownership, exclusive creation, cleanup | `PackIndexTemporaryFileTest` | **specifications** |
| Index installed by an atomic move, synchronised first, no fallback | `PackIndexInstallationTest` | **specifications** |
| The driver delegates the index write to an injectable writer | `PackIndexWriterSeamTest` | structural only; asserts no integrity property |
| The index is copied to the computer before being replaced, and after: one folder per device, last 50 copies and the last of each day, never in the way of the write | `PackIndexBackupTest` | **specifications** |
| A damaged index gets its last known list back, and a pack dropped from it can be listed again | `IndexRestorationTest` | **specifications**, on an ordinary folder — that the device then plays these packs is for a real one to show |
| Directory streams released when a pack copy is interrupted | `FilesWalkResourceLeakTest` | opt-in FAT32 — the leak exists everywhere but is only observable there |
| Windows DOS attributes, `ATOMIC_MOVE` | `WindowsFileSemanticsCharacterizationTest` | Windows only, skipped elsewhere |
| Same, on FAT32 | `Fat32AtomicMoveCharacterizationTest` | opt-in, see below |
| Partition discovery: late mount, cancellation, retry | `DevicePartitionLocatorTest` | |
| Detection by the mounted partition, without libusb | `PartitionWatcherTest` | **specifications** — the fallback when no native library loads, or on request |
| Detection state machine: plug, unplug during search, replug | `FsDeviceDetectionTest` | |
| libusb workers surviving transient failures, backoff, abort | `LibUsbWorkerResilienceTest` | covers the Windows polling path |
| libusb context ownership, shared init, idempotent shutdown | `LibUsbLifecycleTest` | |
| Nothing — proves Maven runs JUnit 5 for this module | `WebUiTestHarnessTest` | `web-ui` module; infrastructure only, asserts nothing about the application |
| Nothing — proves Maven runs JUnit 5 for this module | `MetadataTestHarnessTest` | `metadata` module; infrastructure only, asserts nothing about the application. This module compiles to Java 8 |
| The metadata database is released after every read, and its contents survive a round trip | `DatabaseMetadataServiceResourceTest` | `metadata` module; **specifications** — the four delete cases are Windows-only, since POSIX unlinks an open file and would prove nothing |
| What the metadata databases withstand: damaged file, another process, another encoding | `DatabaseMetadataServiceRobustnessTest` | `metadata` module; **specifications** |
| When the names of the official packs are downloaded again, and what a failure leaves | `OfficialDatabaseRefreshTest` | `metadata` module; **specifications**; nothing reaches the network, so whether the service still answers is not covered |
| When the library may reuse a parsed pack, and when it must re-read the file | `LibraryCacheCoherenceTest` | `web-ui` module; **specifications** — coherence on size and modification time, with the same-size/same-mtime case tested as a stated limit, not as a guarantee |
| What identifies a pack artefact: file digest, canonical tree digest, refusal of unstable reads and of links | `ContentDigestTest` | `web-ui` module; **specifications** — pins the canonical form itself. The junction case is Windows-only, the symbolic-link case Linux-only: neither platform can set up both |
| The provenance ledger: round trip, schema version, and refusal to overwrite a ledger it cannot read | `ConversionProvenanceStoreTest` | `web-ui` module; **specifications** |
| The outcome of a transfer stays available after it was published, with its reason | `TransferTrackerTest` | `web-ui` module; **specifications** |
| What the device routes let through to the device, and how they refuse | `DeviceRoutesTest` | `web-ui` module; **specifications** — real HTTP, stubbed device |
| What each of the six conversions records about itself, and every reason it records nothing | `ConversionProvenanceTest` | `web-ui` module; **specifications** |
| When a conversion is proven to match its source, and every reason it is not | `ConversionVerificationTest` | `web-ui` module; **specifications** — only MATCH removes a confirmation; a path outside the library is refused rather than answered |
| Replacing a pack of the library: the version that was there goes only once the new one is in place | `LibraryReplacementTest` | `web-ui` module; **specifications** |
| Where a library operation may reach: direct children only, links refused, nominal cases intact | `LibraryPathConfinementTest` | `web-ui` module; **specifications** — converted from characterization once the confinement existed. The symbolic-link case is Linux-only and the junction case Windows-only |
| Uploading a zip that holds a pack folder: unpacked under the folder's or the upload's name, archives and unknown zips stored as they were, an entry climbing out refused before anything is written | `LibraryFsPackImportTest` | `web-ui` module; **specifications** |
| Which release a user is told about | `LatestReleaseTest`, `release.test.js` | `web-ui` module; **specifications** — nothing is fetched |
| A conversion releases its source and its temporary even when the reader or writer throws | `ConversionStreamLifecycleTest` | `web-ui` module; **specifications** — asserts the consequence by deleting the work folder, so the three failure cases are Windows-only |
| Which port is used, and whether another STUdio or something else already holds it | `ServerPortTest` | `web-ui` module; **specifications** — real sockets and a real HTTP server; an unusable setting is refused, never replaced by the default |
| Opening the browser, and what happens where `Desktop.browse` is not supported | `BrowserOpenerTest` | `web-ui` module; **specifications** — the methods are substituted, no browser is started |
| The `.studio` folder: created, agent installed, existing content untouched | `UserFolderTest` | `web-ui` module; **specifications** |
| Where the HTTP server can be reached from: the loopback answers, another address of this machine does not | `HttpServerBindingTest` | `web-ui` module; **specifications** — opens real sockets against a real server rather than reading the constant back. The refusal case needs a non-loopback address to aim at and skips where there is none |
| Same, but on the deployed application rather than a bare server | `ServerBindingTest` | `web-ui` module; **specifications** — deploys the real `MainVerticle`, so it proves `start()` uses the address rather than that the address works. It binds the fixed `LISTEN_PORT`, so both cases skip when that port is already taken; `HttpServerBindingTest` is the one that runs unconditionally |

Web UI (`web-ui/javascript`, run by yarn):

| Area | Test file | Notes |
| --- | --- | --- |
| Event bus channel: subscribe while closed, reconnect, no duplicate handlers | `src/services/eventBusChannel.test.js` | drives the real `vertx3-eventbus-client` over a fake SockJS transport |
| Transfer tracking: a lost channel is not a failed transfer | `src/actions/addFromLibrary.test.js` | |
| Editor: what an archive holds, what is read back, both samples through a round trip | `src/utils/archive.test.js` | **characterization**; a recorded defect says KNOWN GAP |
| Editor: which links a diagram accepts, removals, copies, and the preview walking through it | `src/components/diagram/models/models.test.js` | **characterization** |
| Editor: metadata, tray, verification, copy, save, a stage and its assets | `src/components/diagram/PackEditor.test.js` | **characterization** — the real diagram library in jsdom, without layout: dragging a link is not covered |
| Editor without a mouse: adding, linking, unlinking, renaming, toggling | `src/components/diagram/PackEditor.test.js` | **specifications**, in the last block of the file |
| Which artefact a drop sends to the device, when the user is asked, and what a provenance verdict may change | `src/utils/packs.test.js` | the decisions are pure functions; the component is not rendered, so the wiring itself is covered by the Java side |
| Sending a pack that must be converted, the question about the enriched format, the focus after a removal | `components/PackLibrary.test.js` | **specifications** |
| Two dialogs at once: which one has the keyboard | `components/Modal.test.js` | **specifications** |

## Windows filesystem findings

Measured on NTFS, which is what a CI runner's temporary directory uses:

- `new FileOutputStream(hiddenFile)` fails with "access denied". This was the reason originally given
  for writing the index through a temporary file. It is a `java.io` limitation, so it is no longer
  the reason: the temporary exists to keep the index out of band until it can be installed in one
  operation.
- The NIO equivalents (`Files.newOutputStream`, `Files.write`) open the very same hidden file without
  complaint, and preserve the attribute. The constraint is a `java.io` limitation, not a Windows one.
- `Files.copy(src, dst, REPLACE_EXISTING)` succeeds on a hidden target **and clears the hidden
  attribute**, because the attribute is inherited from the source file.
- `ATOMIC_MOVE` is available, and works onto a hidden target — no `AccessDeniedException`, no
  `AtomicMoveNotSupportedException`.
- The attribute follows the source, so marking the replacement file hidden before the move preserves
  it with no post-move fix-up.

## FAT32: not covered by CI

A Lunii uses FAT32, and NTFS results do not transfer to it: FAT32 has no journal, and its rename
semantics are its own. Most of the findings above have since been replayed on one real FAT32 volume
and held — the hidden attribute is lost there too, `ATOMIC_MOVE` worked, handle semantics matched —
but that is one VHD, one Windows version, one cluster size, and no device.

The FAT32 tests exist but are opt-in, because getting a FAT32 volume onto a GitHub-hosted runner
means driving `diskpart` to create and attach a VHD — slow, elevation-dependent, and prone to
failures unrelated to this project. Making every pull request depend on that was judged a worse trade
than leaving the gap explicit. **CI therefore never exercises FAT32**, and the one regression that is
only observable there — `FilesWalkResourceLeakTest` — is not guarded by it.

To run it against a FAT32 volume:

```
mvn -pl driver test -Dstudio.test.fat32.root=E:\
```

Use a spare FAT32-formatted USB stick, or create a VHD by hand (Disk Management → Action → Create
VHD → initialise → new simple volume → format FAT32). The test refuses to run if the target does not
report a FAT filesystem, and refuses again if it finds a `.md` or `.pi` at the root — but do not aim
it at a story teller regardless.

## Known limitations

- **FAT32 is covered only by opt-in tests**, on a single volume, and never by CI. The write path is
  both characterised and exercised there, which closes the measurement gap — it does not close the
  integrity one. Field operations having gone well (see `FIELD-VALIDATION.md`) says nothing about it
  either: those observations predate the write-path changes and were not repeated afterwards.
- **Durability is not tested and cannot be.** No test can establish that `force()` reached the card,
  that the SD controller honoured it, or that a rename survives a power cut. What the tests do
  establish is narrower: that the synchronisation is *requested*, and requested before the index is
  installed.
- **Firmware behaviour is unknown.** Nothing here says how a device reacts to a visible `.pi`, a
  `.pi` whose size is not a multiple of 16, or a stray `.pi.new` at the root.
- **Part of the write path is hardened; part is only described.** The index installation, the
  temporary file, the free-space precheck and the cleanup of a failed upload have specifications and
  have been changed. `deletePack` still rewrites the index before removing the content it points at,
  and is still characterization only. A test passing on that means the behaviour is known, not that
  it is safe.
- **The delete order is a deliberate choice, not an accident.** Removing the index entry before the
  content means a failed removal leaves an unreferenced folder — invisible, and enough to make a
  later upload of that pack refuse, until the check of the device moves it away. Doing it the other way round would be worse: the index would
  point at a folder being dismantled, and what a device makes of a pack whose content is half gone is
  not documented anywhere. The order stays until something safer than either is designed.
- **The critical window is narrowed, not observable.** `PackIndexWriter` is injectable and its
  create / write / sync / install steps can each be made to fail, which is what the installation
  specifications use. What still cannot be observed is the inside of the move itself; proving
  directly what a device sees at that instant remains out of reach, and so does anything about power
  loss.
- **Testability is no longer the obstacle it was.** `FsStoryTellerAsyncDriver` has a package-private
  constructor taking a `DevicePartitionLocator`, `DriverTestSupport` can build an instance without
  running the constructor and point it at a temporary directory, and `LibUsbDetectionHelper` exposes
  a `LibUsbEnvironment` seam with `setEnvironmentForTest`. The workers expose `handleEvents`, `pause`
  and `scanOnce` for the same reason. Nothing here should be read as saying the USB layer is
  trivially testable: everything native still goes through a substituted environment, and the real
  filesystem behaviour of a device is out of reach.
