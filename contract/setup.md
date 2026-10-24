# ODMain setup text

What an admin publishes to every phone of the operation, and what template files hold: the ORBAT, each side's
favourites, the stale hours, each unit's usual targets and the feeds each unit follows. Version 1, unreleased. `:core`'s
tests are the executable fixtures (`core/src/test/kotlin/…/config/SetupTest.kt`, `…/config/SetupBundleTest.kt`,
`…/config/InboxTest.kt`, `…/orbat/OrbatTest.kt`, `…/palette/PaletteTest.kt`, `…/send/TargetTest.kt`,
`…/send/FollowTest.kt`).

## Where it lives

- Published: one file, `odmain-setup.txt`, in TAK Server's tool profile `odmain-setup` (type `Tool`, group `default`).
  A phone reads it from the profile's download, a zip that holds each file as `file<N>/<name>`, in memory: at most 16
  entries and 4 MiB in all, unpacked included, each file at most 512 KiB. Any other file is skipped.
- Template files: the same text without the meta line. They fill an admin's draft only; a phone never takes one as
  its setup.
- The setup comes only from that profile, never from ATAK's preferences.

## Text

UTF-8 lines split at `\n`, at most 139,264 (136 × 1024) characters in all. A published setup starts with the meta
line:

`1|<version>|<published>|<publisher>|<setup id>|<checksum>`

| Field       | Value                                                                                                 |
| ----------- | ----------------------------------------------------------------------------------------------------- |
| format      | `1`                                                                                                   |
| `version`   | a counter, `0` or 1 to 18 digits with no leading zero; each publish takes the next                    |
| `published` | epoch seconds, as `version`                                                                           |
| `publisher` | the callsign the publisher wrote in: 1–24 characters, no `\|`, control or format characters, unsigned |
| `setup id`  | 8 of `[a-z0-9]`, made at the first publish and kept by every later one                                |
| `checksum`  | the CRC-32 of the rest of the text, the lines after the meta line, in 8 lower-case hex digits         |

The checksum shows that the text arrived whole and consistent. It is not security: anyone who can write the profile
can write a matching one.

After the meta line come the sections, each a key on a line of its own and then its lines, in this order:

| Key                       | Required | Lines                                                                      |
| ------------------------- | -------- | -------------------------------------------------------------------------- |
| `odmain_orbat`            | yes      | `<id>\|<designation>\|<APP-6D code>\|<parent id or empty>`, 1 to 500 units |
| `odmain_palette_enemy`    | yes      | `<APP-6D code>\|<label>`, up to 12; none means the built-in favourites     |
| `odmain_palette_unknown`  | yes      | the same                                                                   |
| `odmain_palette_neutral`  | yes      | the same                                                                   |
| `odmain_palette_friendly` | yes      | the same                                                                   |
| `odmain_settings`         | no       | `stale_hours\|<hours>`, `1`–`720`, written only when it is not `24`        |
| `odmain_send_to`          | no       | `<unit id or *>\|<feed or role>\|<name>`, up to 20                         |
| `odmain_feeds`            | no       | `<unit id or *>\|<feed name>`, up to 64                                    |

- A unit's `id` is `[A-Za-z0-9._-]{1,32}`, its designation a label without `/`, its code a friendly land unit ODMain
  draws (`README.md`), and its parent a unit listed before it, or empty for the top.
- A favourite's code has its section's identity, and its label is a label.
- `*` is every unit. A role is one of ATAK's roles that Send to… records; a feed name is one Send to… accepts. No two
  feeds to follow fold alike, and none looks like a usual target's feed without being it.
- Every unit id in `odmain_send_to` and `odmain_feeds` is in the ORBAT.

## What a phone does

- It reads a setup exactly as ODMain writes it, or refuses it whole: a key out of order, twice, missing or unknown,
  any line it would skip, a field out of range, or a checksum that does not match.
- It takes a published setup only with a meta line, and only when its version is the accepted one's or newer, and at
  most 1000 ahead of it. Of one version, every phone picks the same: the later publish, then the publisher, the setup
  id and the checksum decide. A phone's first setup may carry any version.
- Until it takes one, a phone uses the built-in setup: the Finnish rifle company and the built-in favourites.

## Compatibility

A new key goes after the others and is written only when it holds something, so a setup without it reads as before,
checksum and all. An ODMain that does not know a key refuses the whole setup and keeps the one it has: it never
applies part of a setup. So an admin's first publish with a new key leaves phones with an older ODMain on their old
setup, and the admin pane says so (`odmain_feeds`). The format digit changes only when a key or a line changes its
meaning.
