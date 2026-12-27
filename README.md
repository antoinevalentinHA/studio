STUdio – Story Teller Unleashed
===============================

[Instructions en français](README_fr.md)

Create your own interactive stories, and transfer them to and from your Lunii\* story teller.

* **An editor**: draw a story as a diagram, with its images, its sounds and its choices.
* **A library** of your packs on your computer, converted when needed to what your device reads.
* **Careful transfers**: a transfer that fails says why and removes what it had written, and what is left
  over from older accidents can be moved off the card without losing it.

It runs on your computer, in your browser, on Linux, macOS and Windows. Your stories stay there, and
it works offline. When there is a connection, it asks GitHub for the news of this project and whether a
newer version exists, and Lunii for the names and the covers of the official packs, about once a week.

> [!WARNING]
> STUdio relies on reverse engineering. It comes with **no warranty** and **may brick your device**.
> Keep a copy of your packs. This fork has been used on two real devices, both with firmware 3.3; it has
> never been tried on older ones. See [what is known to work](FIELD-VALIDATION.md).

This is an independent fork of [marian-m12l/studio](https://github.com/marian-m12l/studio), which has
seen little activity recently. [What it changes](docs/FORK.md) ·
[Where it is going](docs/PROJECT.md)

Install
-------

1. **Download** an archive from [the releases of this fork](https://github.com/antoinevalentinHA/studio/releases).
   * One that names your system (`windows-x64`, `macos-arm64`, `macos-x64`, `linux-x64`) needs nothing else.
     `macos-arm64` is for Apple Silicon.
   * The one ending in `-dist` works everywhere and needs [Java 11 or later](https://adoptium.net).
     Releases up to `0.4.3-fork.2` only have this one.
2. **Unzip** it.
3. **Run** `studio-windows.bat`, `studio-macos.sh` or `studio-linux.sh`. Not as an administrator.

Your browser opens on STUdio. If it does not, go to <http://localhost:8080>. To stop STUdio, close the
window of the script.

Your packs are in the `.studio/library` folder of your home folder. Updating means unzipping the new
version somewhere else: they stay where they are.

Whenever it changes the list of packs of a device, STUdio keeps a copy of it in `.studio/backup/index`. If
the list is damaged one day, the page says so and offers to restore the last one.

### If something goes wrong

| What happens | What to do |
|---|---|
| macOS refuses to open the script | The archive is not signed. Allow it in *System Settings → Privacy & Security*, or run `xattr -dr com.apple.quarantine <folder>` in a terminal |
| STUdio says that its port is taken | Another program has it. Choose another port, as shown below |
| The volume of the device shows up on the computer, but not in STUdio | Try `-Dstudio.detection=partition`, as shown below |
| Nothing shows up on Windows with an older device (firmware 1.x) | It needs a *libusb* driver. Installing the official Luniistore\* software is the easiest way to get it. Do not run both at once |
| "… items to check on the device" | Leftovers of an interrupted transfer, usually. Click to see them. What you move off the card goes to `.studio/recovered` |
| "The list of packs of the device is damaged" | Do not add or remove anything. Click, then *Restore the list of packs*: only packs whose files are still on the card are listed again |
| Something else | [Report it](https://github.com/antoinevalentinHA/studio/issues). The link in an error message fills in most of the report |

Options are given through `STUDIO_OPTS`:

```sh
STUDIO_OPTS="-Dstudio.port=9090" ./studio-linux.sh           # Linux, macOS
```
```bat
set STUDIO_OPTS=-Dstudio.port=9090
studio-windows.bat
```

| Option | Effect |
|---|---|
| `-Dstudio.port=9090` | Port of the web page. 8080 by default |
| `-Dstudio.open=false` | Do not open the browser |
| `-Dstudio.db.refresh=false` | Do not refresh the names of the official packs |
| `-Dstudio.detection=partition` | Find the device by the volume it mounts instead of through USB. Used by itself where USB is not available. Not for firmware 1.x |

Use
---

### Library and device

A zip of a pack folder copied from a card (`ni`, `ri`, `si` and the folders beside them) can be added to the
library like any other file.

Your library is always shown. When a device is plugged in, its packs appear on the left.

* **Send a pack**: *Send to device*, or drag it to the left. It is converted first if needed.
* **Copy a pack from the device**, **change the order**, **remove**: the buttons under each pack, or drag.

A pack may exist in up to three formats, shown together:

| Format | Used by |
|---|---|
| Archive (`.zip`) | The editor. This is the one to keep and to share |
| FS | Devices with firmware 2 and later, seen as a removable drive |
| Raw (`.pack`) | Older devices, firmware 1.x |

When the library holds both a file the device can read and one that could be converted into it, STUdio
checks whether one was made from the other. If it cannot tell, it asks which one you mean.

### Editor

A pack is a title, a description, a picture, and a diagram:

* a **stage** shows an image, plays a sound, or both;
* an **action** leads from a stage to the next, or offers a choice between several.

Drag them from the left, or click them. To link two of them, drag from one port to the other, or activate
one port after the other with the keyboard.

The editor opens on a sample that shows how it is done. The
[upstream wiki](https://github.com/marian-m12l/studio/wiki/Documentation) has an illustrated guide by
[@appenzellois](https://github.com/appenzellois).

| | Accepted | Recommended |
|---|---|---|
| Images | PNG, JPEG, 24-bit BMP | 320×240. Colours are poorly rendered by the screen of the device |
| Sounds | MP3, OGG/Vorbis, WAVE (signed 16-bit, mono, 32000 Hz) | 44100 Hz for MP3 and OGG |

What a device reads is narrower, and files are converted on the way: 4-bit images and mono 44100 Hz MP3
for FS, where an image of another size is fitted to the screen; 24-bit BMP and WAVE for Raw, where BMP
and WAVE files are copied **unchecked**, so they must already be right.

Develop
-------

```sh
git clone https://github.com/antoinevalentinHA/studio.git
cd studio
mvn clean install        # Java 11+, Maven 3; downloads its own Node
```

The archive is in `web-ui/target/`. `.github/scripts/bundle-java.sh` adds a Java to it for your system.
Every run of the [Packages](https://github.com/antoinevalentinHA/studio/actions/workflows/package.yml)
workflow keeps the archives of all systems for a while.

* [CONTRIBUTING.md](CONTRIBUTING.md): what a change looks like here.
* [TESTING.md](TESTING.md): how to run the tests, what they cover, what they do not.
* [FIELD-VALIDATION.md](FIELD-VALIDATION.md): what was done on real devices. Read it before writing to yours
  with a version you changed.
* [docs/PROJECT.md](docs/PROJECT.md): the state of the project, its choices and what comes next.

See also
--------

* [Moiki](https://moiki.fr/), an online tool to write interactive stories, which exports to STUdio (by
  [@kaelhem](https://github.com/kaelhem))
* [mhios](https://github.com/sebbelese/mhios) was an open library of interactive stories, by
  [@sebbelese](https://github.com/sebbelese). Its site is no longer online; its code is

License
-------

**Mozilla Public License 2.0**, see [LICENSE](LICENSE). The `vorbis-java` library and the `VorbisEncoder`
class are licensed by the Xiph.org Foundation ([LICENSE.vorbis-java](LICENSE.vorbis-java)). The
`com.jhlabs.image` package is licensed by Jerry Huxtable under the Apache License 2.0
([LICENSE.jhlabs](LICENSE.jhlabs)).

STUdio was created by [@marian-m12l](https://github.com/marian-m12l), whose reverse engineering this
exists on top of. [Who else made it](docs/FORK.md#who-made-this). That work is limited to what interoperability requires, and distributes no protected
content.

\* Lunii is a registered trademark of Lunii SAS. This work is in no way affiliated with Lunii SAS.
