# ODMain setup text

What an admin publishes to every phone of the operation that runs ODMain (OpenDefence Main, the ATAK plugin in this
repo), and what template files hold: the ORBAT (order of battle: the operation's units and how they nest), each side's
favourites, the stale hours, each unit's usual targets, the feeds each unit follows and the family plugins' settings.
Version 1. `:core`'s tests are the executable fixtures (`core/src/test/kotlin/…/config/SetupTest.kt`,
`…/config/SetupBundleTest.kt`, `…/config/SetupInboxTest.kt`, `…/config/PluginSettingsTest.kt`, `…/orbat/OrbatTest.kt`,
`…/palette/PaletteTest.kt`, `…/send/TargetTest.kt`, `…/send/FollowTest.kt`). TAK Server, Data Sync feed and the other
terms used here are defined in [the overview](../docs/00-overview.md#words-used-here).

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

| Field       | Value                                                                                                                                 |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| format      | `1`                                                                                                                                   |
| `version`   | a counter, `0` or 1 to 18 digits with no leading zero; each publish takes the next                                                    |
| `published` | epoch seconds, as `version`                                                                                                           |
| `publisher` | the callsign the publisher wrote in: 1–24 characters of the Basic Multilingual Plane, no `\|`, control or format characters, unsigned |
| `setup id`  | 8 of `[a-z0-9]`, made at the first publish and kept by every later one                                                                |
| `checksum`  | the CRC-32 of the rest of the text, the lines after the meta line, in 8 lower-case hex digits                                         |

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
| `odmain_plugins`          | no       | `<provider>\|<setting>\|<value>`, up to 32                                 |

- A unit's `id` is `[A-Za-z0-9._-]{1,32}`, its designation a label without `/`, its code a friendly land unit ODMain
  draws ([the wire contract's land unit codes](README.md#land-unit-codes)), and its parent a unit listed before it, or
  empty for the top.
- A favourite's code has its section's identity, and its label is a label.
- `*` is every unit. A role is one of ATAK's roles that Send to… records; a feed name is one Send to… accepts.
- A unit's usual targets are its `odmain_send_to` lines: the first is its one-tap target in Send to…, the next its
  alternative. A unit without lines takes its nearest parent's, else those of `*`.
- No two feeds to follow fold alike, and none looks like a usual target's feed without being it. Two names fold alike
  when they are equal after dropping spaces and hidden characters, taking each Cyrillic, Greek, fullwidth or letterlike
  letter drawn like a Latin one as that letter, and case-folding (`core/src/main/kotlin/…/item/NetText.kt`, `fold`).
- Every unit id in `odmain_send_to` and `odmain_feeds` is in the ORBAT.
- A plugin's setting is its `provider`, `setting` and `value` by the grammars of `IN-ATAK.md` (Grammars, Settings),
  each provider and setting once, in order of provider and then setting. ODMain reads no meaning into a value, and
  keeps the lines of plugins it does not know.

## What a phone does

- It reads a setup exactly as ODMain writes it, or refuses it whole: a key out of order, twice, missing or unknown,
  any line it would skip, a field out of range, or a checksum that does not match.
- It takes a published setup only with a meta line, and only when its version is the accepted one's or newer, and at
  most 1000 ahead of it. Of one version, every phone picks the same: the later publish, then the publisher, the setup
  id and the checksum decide. A phone's first setup may carry any version.
- Until it takes one, a phone uses the built-in setup: the built-in favourites and the built-in ORBAT, one Finnish
  rifle company (jääkärikomppania), `1K` with id `k`, and its platoons and squads, such as the rifle platoon `1J` with
  id `k-j1` (`core/src/main/kotlin/…/orbat/Orbat.kt`, `FINNISH_RIFLE_COMPANY`).
- The built-in ORBAT is an example, never a user's unit. Until the phone takes a setup, My unit, a friendly mark's
  Unit cell and a plugin's pick (`IN-ATAK.md`, Units) open no unit picker and say that no units are published for this
  server yet. A My unit picked from it by an earlier ODMain is not used: My unit is none until the phone takes a
  setup.
- It uses only the setup it took from the TAK server ODMain is bound to: the first one it calls, or another one the
  user says to use in ODMain's menu. Bound to another server, it uses the built-in setup until it takes that server's,
  and My unit is none. The first setup it takes from a server after another server's clears My unit, and a card on the
  map asks the user to pick it: no unit carries over from the other server's ORBAT, by id or by designation path. It
  keeps one setup only. Bound back to the old server before it took another server's setup, it uses the old server's
  setup and My unit again at once. After it took another server's setup, it takes the old server's again whatever its
  version, and asks for My unit again.

## Compatibility

A new key goes after the others and is written only when it holds something, so a setup that does not use it is
written, checksum and all, as by an ODMain that does not know the key. An ODMain that does not know a key refuses the
whole setup and keeps the one it has: it never applies part of a setup. So an admin's first publish with a new key
leaves phones whose ODMain does not know it on their old setup; before the first publish with `odmain_feeds`, and the
first with `odmain_plugins`, the admin pane warns of this. The format digit changes only when a key or a line changes
its meaning.
