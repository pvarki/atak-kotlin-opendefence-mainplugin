# ODMain in-ATAK API

How a family plugin (another OpenDefence ATAK plugin) in the same ATAK works with ODMain (OpenDefence Main, the ATAK
plugin in this repo): it offers to act on a mark, as a Hand to entry in Send to… and on the Inbox's card, or on a map
item, as a destination row in Send to… or as a check row that goes with a send to a feed, and ODMain hands it the item
when the user taps, or sends. It may also put a button on ODMain's thumb bar (The thumb bar), ask about the units of
ODMain's ORBAT (Units), take and answer the fire requests ODMain carries (Fires), and have settings that ODMain's admins
set for the whole operation (Settings).
Version 1. `:core`'s tests are the executable fixtures (`core/src/test/kotlin/…/handoff/HandoffApiTest.kt`,
`…/handoff/HandoffRegistryTest.kt`, `…/handoff/MapMarkTest.kt`, `…/handoff/BarApiTest.kt`, `…/handoff/BarRegistryTest.kt`,
`…/handoff/UnitApiTest.kt`, `…/handoff/FiresApiTest.kt`, `…/handoff/FiresRegistryTest.kt`, `…/handoff/MarkOpenApiTest.kt`,
`…/handoff/SettingsApiTest.kt`, `…/handoff/SettingsRegistryTest.kt`). CoT (Cursor on Target), AtakBroadcast, provider and the
other terms used here are defined in [the overview](../docs/00-overview.md#words-used-here).

ODMain shows an entry and hands over the item as the user saw it at the tap. Everything after that is the provider's:
its sheet, its Send, its wire format, its audience and its signing. ODMain never parses, stores, relays or sends a
provider's data, and sends no CoT for a hand-off. A provider's rows in ODMain's Inbox are in `in-atak/inbox-v1.md`.

## Transport

- `AtakBroadcast` inside ATAK's process only, never an Android system broadcast. Actions start with
  `fi.opendefence.atak.main.api.`, written `P.` below; a reply goes to `<action>.result`.
- Every extra is a String of at most 64 characters, with no control or format (bidi) characters. A sender puts at
  most 16 extras in a message, and at most 20 in `P.HANDOFF`.
- Every message carries `v`, the API version: `1` to `999` in ASCII digits, with no leading zero.
- A receiver reads only the extras listed for the message, with `getStringExtra`. It never reads a Parcelable or
  Serializable extra and never walks the Bundle, so it ignores any other extra. A message with a listed extra
  missing or malformed is dropped whole, never half-applied. The one exception is a malformed `hae` or `ce` of
  `P.MARK_OPEN`, which is left out, as that message says.
- A new optional extra keeps `v`, since receivers ignore it; a changed meaning bumps `v`. After a release bumps `v`,
  ODMain also accepts `v`−1 until its next minor version (`X.Y`).
- While recording, ATAK copies every broadcast to the metrics receivers in its process. So extras never carry
  credentials, signing keys or message content, and the only tokens they carry are the bus tokens (Trust). A
  position is fine: code in ATAK's process can read the map anyway.

## Trust

- Any app on the device can put a message on the bus. ATAK's `ATAKActivity` is exported and re-broadcasts on
  AtakBroadcast the `internalIntent` extra of any intent it is started with, whatever its action and extras (ATAK
  5.6.0.18). So no receiver can tell who sent a message, and neither the action nor `provider` proves anything.
- Only code in ATAK's process can read the bus. So a token that only ever travels on the bus proves that its sender
  reads the bus, which makes it code in ATAK's process. A token never tells one plugin from another, and it is no
  secret from them or from ATAK's metrics receivers.
- `nonce` is ODMain's token, new at each ODMain start, sent in DISCOVER and in every PING.result. OFFER, WITHDRAW,
  BAR_OFFER, BAR_WITHDRAW, BAR_BADGE, SETTING_OFFER and SETTING_WITHDRAW echo it; ODMain drops one without it and
  counts it as forged.
- `key` is the provider's token, new at each provider start, sent in OFFER, BAR_OFFER and SETTING_OFFER. ODMain echoes
  it in HANDOFF, BAR_TAP, SETTING and SETTING_PICK, and the provider in the result. A provider drops a HANDOFF or BAR_TAP
  without its key; ODMain drops a result without its call's key and counts it as forged.
- DISCOVER and PING carry no echo, so any app can forge them. A provider therefore takes the `nonce` only from the
  reply to its own PING, whose `id` is a fresh token that no app outside ATAK's process can read or guess, and takes a
  DISCOVER only as a cue. A forged DISCOVER costs a PING and changes no provider's state; a forged PING costs a reply
  that no app outside ATAK's process can read. PING says what a reply proves.
- Never log a token, and never copy the bus out of ATAK's process: a plugin that does, such as a metrics recorder
  writing to shared storage, hands other apps the tokens until the next start.

## Grammars

| Name      | Value                                                                                         |
| --------- | --------------------------------------------------------------------------------------------- |
| provider  | `[a-z][a-z0-9_]*(\.[a-z0-9_]+){2,}`, at most 48 characters, e.g. the provider's package name  |
| topic     | `[a-z][a-z0-9-]{0,15}`                                                                        |
| label     | 1–24 characters of the Basic Multilingual Plane, no `\|`, control or format characters        |
| uid       | the CoT uid grammar `[A-Za-z0-9._:-]{1,64}`                                                   |
| token     | 32 lower-case hex characters from a cryptographic random source, e.g. a UUIDv4 without dashes |
| call      | token, new for every hand-off, every tap on a bar button and every pick of a setting          |
| ver       | `[0-9.+]{1,16}`, e.g. `1.0.0+261016`                                                          |
| text      | 1–24 characters, by the rule below the table                                                  |
| bar label | a text of 1–12 characters                                                                     |
| icon      | provider, or provider and further `.`-separated `[a-z0-9_]+` parts; at most 64 characters     |
| count     | `0`–`99` in ASCII digits, no leading zero                                                     |

A text is made of characters of the Basic Multilingual Plane, so no emoji. It has no `|`, control, format, line or
paragraph separator, private-use, unassigned (by the phone's Unicode tables) or noncharacter code point, and no
character that draws nothing: the combining grapheme joiner, the Hangul fillers, the Khmer inherent vowels, the
variation selectors, the blank Braille pattern or the object replacement. It has at most 2 combining marks in a row
and none first, and at least one character that is neither a space nor a mark. ODMain drops a BAR_OFFER whose `label`
or `label_fi` is not a bar label as malformed, without a reply, and leaves out of a HANDOFF a `name` or an `owner`
that is not a text.

## `P.HANDOFF_DISCOVER`, ODMain to all

`v`, the highest version ODMain speaks, `vmin`, the lowest, and `nonce`, a token new at each ODMain start. Sent when
ODMain starts, when the ODMain menu (its settings pane, OpenDefence Main in ATAK's menu) opens, after a miss that
keeps the offer and with every tap on a bar button, never in answer to a provider's message.

Any app can forge one, so a provider takes it only as a cue: when its `nonce` is the one the provider holds, the
provider OFFERs and BAR_OFFERs; else it PINGs, and offers with the `nonce` of the reply. It never takes a `nonce` from a
DISCOVER.

## `P.HANDOFF_OFFER`, provider to ODMain

One message per topic.

| Extra      | Required | Value                                                                                   |
| ---------- | -------- | --------------------------------------------------------------------------------------- |
| `v`        | yes      | the version the provider speaks                                                         |
| `provider` | yes      | provider                                                                                |
| `topic`    | yes      | topic                                                                                   |
| `label`    | yes      | label, e.g. `Drone task`                                                                |
| `label_fi` | no       | label in Finnish; ODMain shows the one matching its language                            |
| `app`      | yes      | label of at most 16 characters: the name ODMain shows for the provider                  |
| `symbol`   | yes      | a 20-digit APP-6D code that ODMain and ATAK draw, version `10` or `11` (`README.md`)    |
| `ids`      | yes      | the identities it takes, as letters with no separator, e.g. `hunf`                      |
| `roles`    | no       | comma-separated ATAK role names, each a label; only these roles see the entry           |
| `ver`      | yes      | the provider's version                                                                  |
| `nonce`    | yes      | ODMain's `nonce`, from the reply to the provider's own PING                             |
| `key`      | yes      | token: the provider's own, new at each start; ODMain echoes it in every HANDOFF         |
| `where`    | no       | `send`: a destination row in Send to…; `feed`: a check row there; else a Hand to entry  |
| `any`      | no       | `1`, only with `where=send` or `where=feed`: every item Send to… shows, not only `ids`  |
| `note`     | no       | a text, only with `where=feed`: the line under the check row, e.g. the chat it links to |

`ids` names each identity once: `h` hostile, `u` unknown, `n` neutral, `f` friend. `roles` names each role once, as
ATAK spells it, with no space around a comma; it only gates what ODMain shows, and is not access control. `app` is
never ODMain's own name: ODMain drops an offer whose `app` reads as `ODMain` or `OpenDefence Main`, in any case,
spacing or punctuation, with accents, letters drawn as punctuation, a dotted or dotless i, an l or a 1 for an I, a 0
for an O, or lookalike letters, compared whole (`ODMain Maps` is allowed).

Send to… is ODMain's list of destinations, on an item's radial menu and on the after-place card, the card shown after
placing a mark. A `where=send` row shows `app` beside the label, e.g. `Chat…, ODMatrix`. `symbol` and `ids` are
required with `where=send` too, so that an ODMain that does not know `where` and `any`, and so ignores them, shows the
offer as a Hand to entry for marks of `ids`.

A `where=feed` offer is a check row in Send to…, for a plugin that acts on an item after the user sends it to a feed,
such as ODMatrix's Link in chat. A tap on the row only ticks it. When the user then sends the item to a feed from that
Send to…, ODMain hands the item to the plugin as it does for a Send to… row, with one more extra, `feed`
(HANDOFF). It is never a Hand to entry and never a Send to… row. An ODMain that does not take it drops the offer whole,
so a provider offers `where=feed` only when the reply to its PING lists `feed` in `has`. `any=1` is allowed with it as
with `send`, and refused without a `where`. `note` with any other `where`, or without one, drops the offer as malformed.
`note` may change from one OFFER to the next without a WITHDRAW; a changed `note` is a changed offer for the rate limit.

## `P.HANDOFF_WITHDRAW`, provider to ODMain

`v`, `provider`, `nonce` as in OFFER, and `topic`; without `topic`, every topic of the provider.

## `P.HANDOFF`, ODMain to providers

ODMain sends it only after the user taps its entry, but any app can forge one (Trust). A provider acts only on one
with its own `provider` and `key`.

| Extra                     | Required | Value                                                                                     |
| ------------------------- | -------- | ----------------------------------------------------------------------------------------- |
| `v`                       | yes      | the version of the offer it answers                                                       |
| `call`                    | yes      | call, new for every hand-off                                                              |
| `provider`, `topic`       | yes      | from the offer                                                                            |
| `key`                     | yes      | the `key` of the offer                                                                    |
| `uid`                     | yes      | uid of the item                                                                           |
| `type`                    | yes      | its CoT type, `[a-z](-[A-Za-z0-9]+)*`, e.g. `a-h-G-U-C-I`                                 |
| `sidc`                    | no       | its 20-digit APP-6D code, from `<__milicon>`, in version `10` whatever version that holds |
| `name`                    | no       | its name, a text                                                                          |
| `lat`, `lon`              | yes      | WGS 84 decimal degrees with 6 places, `-90`–`90` and `-180`–`180`                         |
| `hae`                     | no       | height above the ellipsoid, metres with 1 place, `-100000`–`100000`                       |
| `ce`                      | no       | circular error, metres with 1 place, `0`–`100000`                                         |
| `time`                    | yes      | when the item was observed, epoch milliseconds (below)                                    |
| `own`                     | yes      | `1` if it is one of the marks ODMain placed on this device, else `0`                      |
| `owner`, `unit`, `n`, `a` | no       | `o`, `u`, `n` and `a` of its `<__odmain>` detail, validated (`README.md`); `owner` a text |
| `feed`                    | no       | only for a `where=feed` offer: the feed the item was sent to, as Data Sync lists its name |

This is the item as the user saw it at the tap. Its `time` is when the item was observed, never later than when ATAK
took it in: the placing time of its `__odmain t` (`README.md`), else, for an item with `__odmain`, when its copy was
sent; for any other item, when ATAK took it in. ODMain hands an item it reads no identity from, such as most `b-m-p-…`
points, a drawing (`u-d-…`), a range and bearing line (`u-rb-a`) or a route (`b-m-r`), only to a `where=send` offer with
`any=1`. For an item that is not a point, `lat` and `lon` are the centre of its bounds as ATAK holds them, and `sidc`,
`hae` and `ce` are absent. Its uid proves nothing about who placed it: any enrolled user can reuse a uid.
So `own` is a hint, not proof: ODMain never takes it from the sender's `parent_uid` or `owner`, but a reused uid can
still change a mark this device placed.

`feed` is the name Data Sync gives the feed, at most 64 characters, with no `|`, control or format characters. ODMain
sends the HANDOFF of a feed row once it has handed the item to Data Sync, not once TAK confirmed it, so `feed` says
where the item was sent, never that it arrived. With every optional extra a HANDOFF has 20 extras, the most it ever has.

## `P.HANDOFF.result`, provider to ODMain

`v`, `call` and `key` from the hand-off, and `state`:

- `open`: the provider's sheet is up;
- `cancel`: the user closed it without sending;
- `sent`: the user sent, and the provider confirmed it on screen;
- `refused`: the provider will not act on this item.

ODMain takes each state once per call, only for a call it issued and only with the call's `key`. `cancel`, `sent`
and `refused` end the call. A `sent` on a `where=send` or `where=feed` row is a share: ODMain does not record the item as
handed on.

## `P.PING`, any plugin to ODMain

`v` and `id`, `[A-Za-z0-9._-]{1,32}`. ODMain replies to `P.PING.result` with `v`, `vmin`, the same `id`, `ver`,
ODMain's version, `nonce`, this start's, and `has`. No reply within 500 ms means ODMain is absent.

`has` lists the additions this ODMain takes, as lower-case words joined by `,` with no space, in this order: `feed,pick`.
It is `[a-z]+(,[a-z]+)*`, at most 64 characters. `feed` is `where=feed` in OFFER, and `pick` is `pick=1` in SETTING_OFFER.
A provider uses an addition only when `has` lists its word, and ignores a word it does not know. A reply without `has`
lists none, as an ODMain from before the words did. Adding a word keeps `v`, as any optional extra does.

ODMain answers any PING, so a PING proves nothing about its sender. A reply proves that code in ATAK's process
answered only when `id` is a fresh token, because any app can forge a reply to an `id` it can guess, such as a fixed
name. It never proves that ODMain answered. So a provider sends a new token as `id` with every PING, takes only the
reply to its latest one, and trusts nothing on PING alone: a reply keeps its own radial button away on the items Send
to… lists and gives it the `nonce` that OFFER and WITHDRAW echo, and the provider acts only on a HANDOFF with its
`key`.

## What ODMain does

- It shows a Hand to entry, in Send to… and on the Inbox's card, only for a point mark with a valid uid that is neither
  this device's own marker nor a TAK contact, and only for a live offer without `where` whose `ids` take the mark's
  identity.
- It shows Send to… only on an item with a valid uid that is a point (`a-…`, `b-m-p-…`), a drawing (`u-d-…`), a
  range and bearing line (`u-rb-a`) or a route (`b-m-r`), and never on this device's own marker, a TAK contact or a
  machine's track (an `a-…` whose `how` starts `m-`). A live `where=send` offer is a row there for every such item
  with `any=1`, else only for a point mark whose identity its `ids` take.
- Either way, only for an offer whose `roles`, if any, hold this device's role. Nothing is offered while draw mode, the
  pen, the firing-area editor or one of ODMain's sheets is up.
- It shows a check row in Send to… for each live `where=feed` offer that takes the item, after Role › (and the caption
  that says the item is placed, if shown) and before the Send to… rows of plugins. The row reads `<label>, <app>`, with
  `note` under it, and a check mark that shows whether it is ticked. A feed row takes the items a `where=send` row of
  that offer takes (`any=1`: every item Send to… lists, else a point mark whose identity `ids` takes). It shows only
  while Send to… is for one item, never for several marks as one, and only while a feed row in that sheet is open: a
  row under Feed › that is not muted. An item already in a feed mutes every one.
- A tap on a check row ticks it, or unticks it, and sends nothing. At most one feed row is ticked: ticking one unticks
  any other. ODMain keeps the ticked offer on this phone, so the next Send to… shows it ticked while that offer is live.
  None is ticked at first.
- When a feed row is ticked and the user sends the item to a feed from that Send to… (the favourite row, the admin's
  alternative or a row under Feed ›), and that send handed at least one item to Data Sync, ODMain hands the item to the
  ticked offer after the sheets close, with `feed`. A send to a role starts none, and neither does a send that sent
  nothing.
- It never acts on an offer without a tap.
- It keeps at most 4 providers, 4 topics each and 8 in all. A repeat of an offer it holds is free; it ignores more
  than 10 other OFFERs a minute from one provider for the rest of that minute. A feed row counts as a topic. The `label`,
  `label_fi` and `symbol` of a provider's topic hold until WITHDRAW: an OFFER that changes them is refused, and any other
  change, `note` too, updates the offer in place. A provider may WITHDRAW and OFFER again at any time, e.g. at sign-out and sign-in: its entry goes
  and comes back, with no warning.
- It keeps one call in flight per mark, until `open`, a final state or 3 s. No `open` within 3 s is a miss: ODMain
  sends DISCOVER again and keeps the offer. After 3 misses in a row it drops the provider's offers, and that miss
  sends no DISCOVER; any result clears the count, and any later OFFER brings the offer back, such as the reply to the
  DISCOVER sent when the ODMain menu opens.
- It tells the user when a provider replies `refused`, or loses the offer before `open`.
- It ignores an offer outside `vmin`–`v` and counts it for the AUDIT log, without content; it tells the user nothing.
- It drops a well-formed OFFER or WITHDRAW without this start's `nonce`, and a result without its call's `key`, and
  counts each for the AUDIT log as forged, without content. It checks the `nonce` before any limit, so a forged OFFER
  takes no provider's room or rate. After ODMain restarts, an OFFER or WITHDRAW of the run before is forged.

## The chooser and its target block

The Inbox's card offers a mark's Hand to entries as one chip, a button in the card's row of actions. With one live
offer for the mark, the chip reads as that offer's Send to… row, `<label>, <app>`, and hands the mark to it. With two
or more, it reads `Request…` and opens ODMain's chooser: a sheet with the target block on top, then one row per offer,
the one used last first, marked with a dot. A row closes the chooser before the hand-off goes out.

The target block is the mark as the user saw it at the tap, the snapshot that HANDOFF carries:

- its symbol, or its identity's plain frame where it has no APP-6D code ATAK can draw;
- its name, without a placing stamp at its start (`README.md`), or its identity's word where it has no name;
- `by you` for one of this device's own marks, else `by <owner>` where it carries `o`, else nothing;
- how long ago it was observed, as `Seen just now` or `Seen <age> ago`, and `Seen <age> ago, may have moved` once it
  is stale; in the ageing colour once it is no longer fresh;
- its MGRS, on its own line under its age.

## What a provider must do

- At start, make a new `key` and PING ODMain: OFFER and WITHDRAW echo the `nonce` of the reply.
- On each DISCOVER, OFFER every topic when its `nonce` is the one held, else PING and OFFER on the reply. WITHDRAW on
  stop with the `nonce` held. Take a `nonce` only from the reply to its own latest PING, never from a DISCOVER.
- Act only on a HANDOFF with its own `provider` and `key`, and echo the `key` in every result.
- Offer `where=feed` only when the reply to its own PING lists `feed` in `has`, and `pick=1` only when it lists `pick`.
- Reply `open` within 3 s of a hand-off, or `refused`.
- On a Hand to sheet, show the snapshot's target block first, as ODMain's chooser shows it (The chooser and its
  target block), and act on the snapshot.
- On a Hand to sheet, make the user choose when the live mark has moved more than 50 m since the tap; block Send
  while the mark is gone or its identity is no longer taken.
- On a Hand to sheet, put Send on the right, strong, ignoring taps for its first 500 ms and disabled at the first tap,
  with Cancel apart from it. A touch outside never closes a sheet that can send. Confirm every send on screen.
- With `where=feed`, the item was handed to Data Sync before the HANDOFF came. It may share the live item it finds by
  `uid`, after the checks of a `where=send` row, and takes `feed` as the feed it was sent to, never as proof that it
  arrived.
- With `where=send`, keep its own selection UI as it is without ODMain, where one tap on a destination sends; ignore
  taps on it for its first 500 ms, and confirm every send on screen. The three Hand to sheet rules above do not
  apply. It may share the live item it finds by `uid` (a point, a drawing, a range and bearing line or a route), not
  only the snapshot, after checking the live item against its own rule: it replies `refused` when the item is gone,
  this device's own marker, a TAK contact or a machine's track.
- On a second hand-off for a mark that already has an open request, open that request, never a blank form.
- Add no radial button or after-place entry of its own while ODMain answers PING, on an item that Send to… lists:
  a `uid` matching the uid grammar, of type `a-…`, `b-m-p-…`, `u-d-…`, `u-rb-a` or `b-m-r`, and never this
  device's own marker, a TAK contact or a machine's track. On any other item it may keep its own entry. A change
  to this list changes the API's meaning, so it bumps `v`.
- Follow the OpenDefence family look: dark sheets, targets of at least 44 dp, Cancel always on screen and the map
  dimmed 45 % behind a sheet; a `where=send` selection UI is exempt.
- Read only the extras listed here and ignore any other, so that an optional extra added later keeps `v`.
- Validate every message from ODMain as ODMain validates the provider's: any app on the device can send them.
- Put no secrets in extras, and never log a token.

## The thumb bar

ODMain's thumb bar is fixed to the map's bottom-left corner in two rows, as wide as its buttons. The top row holds only
the Inbox, above the bottom row's first button. The bottom row starts with at most 5 family plugins' buttons, e.g.
ODMatrix's Chat and then ODVoice's Voice, ordered by provider id, so the order never depends on which offer came first.
ODMain's Markers follows. Where two rows cannot sit flush beside ATAK's widgets in the map's bottom-right corner, such
as its self box (its own-position readout), the bar has one row, the Inbox at its left end, beside them where that row
fits and else just above them. Upright it keeps clear of nothing else: it stays where it is over an open pane's handle
and ATAK's location-source line. On its side it keeps clear of those too, and has one row while an ATAK pane is open or
where the Inbox would reach ATAK's zoom buttons. Each button is an icon with its label under it and an optional red
badge with a count; a label never gets smaller to fit. A tap on a provider's button only tells the provider, which opens
its own UI. A provider that answers PING keeps its own ATAK toolbar button as it wishes: the bar is extra.

### `P.BAR_OFFER`, provider to ODMain

One button per provider.

| Extra      | Required | Value                                                                                              |
| ---------- | -------- | -------------------------------------------------------------------------------------------------- |
| `v`        | yes      | the version the provider speaks                                                                    |
| `provider` | yes      | provider                                                                                           |
| `topic`    | yes      | topic, naming the button in BAR_WITHDRAW, BAR_BADGE and BAR_TAP                                    |
| `label`    | yes      | bar label, shown under the icon, e.g. `Chat`                                                       |
| `label_fi` | no       | bar label in Finnish; ODMain shows the one matching its language                                   |
| `app`      | yes      | as in OFFER                                                                                        |
| `icon`     | yes      | icon: the identifier of the provider's own ATAK toolbar item (`ToolbarItem.Builder.setIdentifier`) |
| `ver`      | yes      | the provider's version                                                                             |
| `nonce`    | yes      | ODMain's `nonce`, from the reply to the provider's own PING                                        |
| `key`      | yes      | token: the provider's own, as in OFFER; ODMain echoes it in every BAR_TAP                          |

ODMain draws the icon ATAK already holds for that toolbar item (`NavButtonManager.getModelByReference(icon)`), copied,
scaled into the bar's icon box at a fixed size and tinted white: the picture ATAK shows on its own toolbar. A provider
never sends an image, and ODMain never loads another package's resources or code. So the provider adds its toolbar
item before it offers, and keeps it while the offer is live; ODMain keeps the picture it copied.

ATAK may hold the picture of a toolbar item only a moment after the provider adds it. So ODMain holds an offer that
passes every check but this one, briefly: it looks for the picture again on its next two turns and a few times more
up to 3 s after the offer, shows the button as soon as the picture is there, and refuses the offer only once every
look has run without it: 3 s after the offer, or a few turns later if ATAK's main thread stalled. A held offer counts
as a button under the limits below, so it never pushes a live one off; ODMain keeps a BAR_BADGE for it to show with
the button, sends it no BAR_TAP, and drops it at a BAR_WITHDRAW or when ODMain stops. A newer BAR_OFFER from its
provider that ODMain takes or holds replaces it; one ODMain refuses leaves it held.

ODMain refuses a button:

- whose `label` or `label_fi` reads as Friendly, Omat, Observations, Havainnot, Inbox, Saapuneet, Markers, Merkit,
  Enemy, Vihollinen, ODMain or OpenDefence Main, compared as OFFER compares `app` with ODMain's name (`Inb0x`, `In box`
  and a Cyrillic `Іnbox` read as Inbox; `Inboxes` is allowed);
- whose `icon` is one of ODMain's own toolbar items, or one ATAK still holds no picture for at the last of those
  looks;
- of a provider that already has one, or when 5 are on the bar, held offers counted;
- that would leave no room: with it, the bar would not sit flush beside ATAK's widgets in the map's bottom-right corner
  upright, in two rows or in one, held offers counted. Offers ODMain took before its bar was on the map are refused so
  when it comes, the newest first, before any shows.

Further offers are refused without a warning to the user.

### `P.BAR_WITHDRAW`, provider to ODMain

As WITHDRAW: `v`, `provider`, `nonce`, and `topic`; without `topic`, every button of the provider.

### `P.BAR_BADGE`, provider to ODMain

`v`, `provider`, `topic`, `nonce` as in BAR_OFFER, and `count`: the number in the button's red badge, `0` for none.
ODMain shows a count only on a button it holds, and keeps none across a BAR_WITHDRAW or its own restart.

### `P.BAR_TAP`, ODMain to the provider

ODMain sends it when the user taps the provider's button: `v`, the version of the offer, `provider`, `topic`, `key`
and `call`, new for every tap. It carries nothing of the map. Any app can forge one (Trust), so a provider acts only on
one with its own `provider` and `key`, and then opens its own UI. A tap needs no reply.

### What ODMain does with the bar

- It shows a button only while its offer is live, at the start of the bottom row, ordered by provider id.
- A repeat of a button it holds is free; it ignores more than 10 other BAR_OFFERs a minute from one provider, and more
  than 60 changes of count a minute, for the rest of that minute. A count it already shows is free. The `label`,
  `label_fi` and `icon` of a button on the bar hold until BAR_WITHDRAW: a BAR_OFFER that changes them is refused, and
  any other change updates the button in place.
- With each tap it sends a DISCOVER. A tap after which no BAR_OFFER or BAR_BADGE of the button comes within 3 s is a
  miss, and 3 misses in a row take the button off the bar; either message resets the misses, and a later BAR_OFFER
  brings the button back, such as the reply to the DISCOVER sent when the ODMain menu opens.
- It checks the `nonce` first, as for OFFER, and counts every refusal for the AUDIT log, without content.
- The bar hides while draw mode, the pen, the firing-area editor or one of ODMain's sheets is up.

### What a provider must do for the bar

- Add its own ATAK toolbar item, then BAR_OFFER with that item's identifier as `icon`, on each DISCOVER as for OFFER.
- Answer every DISCOVER with its BAR_OFFER at once, never debounced (a repeat costs nothing): ODMain takes a tap with
  no BAR_OFFER or BAR_BADGE of the button within 3 s as a miss, and drops the button after 3 in a row.
- After each BAR_OFFER, send its count with BAR_BADGE if it is not `0`, and again whenever it changes, at most once a
  second.
- Act only on a BAR_TAP with its own `provider` and `key`, and open its own UI; never take map data from one.
- BAR_WITHDRAW on stop with the `nonce` held.
- Never name its button as one of ODMain's.

## Units

A family plugin that works by unit asks ODMain about the units of its ORBAT (order of battle, `setup.md`) instead of
keeping units of its own: this device's own unit (My unit), what a unit is called and which units are above it, and the
user's pick of a unit in ODMain's own unit picker. The ids are those of the ORBAT in use, the same `u` that marks carry
(`README.md`), so a provider can compare a mark's unit with the units it asked about. ODMain never sends the whole
ORBAT: a provider asks about the units it needs.

| Name  | Value                                                                                                      |
| ----- | ---------------------------------------------------------------------------------------------------------- |
| unit  | an ORBAT id, `[A-Za-z0-9._-]{1,32}`                                                                        |
| path  | a unit's designation path as ODMain shows it, e.g. `1R/1J`: 1–64 characters by the text rule (Grammars)    |
| sidc  | a unit's APP-6D code, 20 ASCII digits                                                                      |
| setup | the setup in use: its setup id, `:` and its version, e.g. `ab12cd34:17`, or `builtin` for the built-in one |

### `P.UNIT`, any plugin to ODMain

| Extra  | Required | Value                                       |
| ------ | -------- | ------------------------------------------- |
| `v`    | yes      | `1`                                         |
| `id`   | yes      | a token, new for every call                 |
| `unit` | yes      | a unit, or `mine` for this device's My unit |

ODMain replies to `P.UNIT.result` with `v`, the same `id`, `asked` (the `unit` asked, as given), `setup` and, when the
unit is in the ORBAT in use (for `mine`, when My unit is set and in it):

| Extra         | Value                                                                            |
| ------------- | -------------------------------------------------------------------------------- |
| `unit`        | the unit's id                                                                    |
| `path`        | its designation path                                                             |
| `sidc`        | its APP-6D code                                                                  |
| `up1` … `up8` | the ids of the units above it, nearest first, as many as there are and at most 8 |

A reply without `unit` says the unit is not in the ORBAT in use, or no My unit is set. ODMain answers any UNIT, as it
answers PING, so a reply proves only what a PING reply proves: a provider sends a new token as `id` with every call,
takes only the reply to a call of its own, and holds what it learned for one `setup`.

### `P.UNIT_PICK`, provider to ODMain

| Extra   | Required | Value                                                |
| ------- | -------- | ---------------------------------------------------- |
| `v`     | yes      | `1`                                                  |
| `id`    | yes      | a token, new for every pick                          |
| `nonce` | yes      | ODMain's, from the reply to the provider's own PING  |
| `title` | yes      | a text: the picker's title, e.g. `Who asks`          |
| `under` | no       | a unit: only it and the units under it are offered   |
| `at`    | no       | a unit: the picker opens there, among its neighbours |
| `mine`  | no       | `1`: the pick becomes this device's My unit          |

ODMain opens its unit picker, the one the marker popup's Unit cell opens, and replies to `P.UNIT_PICK.result` with
`v`, the same `id`, `state` (`picked`, `cancel` or `busy`) and, with `picked`, `unit`, `path`, `sidc` and `setup`. It
replies `busy` at once, opening nothing, while draw mode, the pen, the firing-area editor or one of its own sheets is
up, or while another pick is open. The picker shows the units only, not the marker popup's other rows, and a pick
with `mine` changes My unit exactly as ODMain's own Unit setting does.

### `P.UNITS_CHANGED`, ODMain to all

`v` and `setup`. ODMain sends it when it takes a new setup into use and when My unit changes. Any app can forge it, so
a provider takes it only as a cue to ask again.

### What ODMain does with units

- It answers from the setup in use and My unit as they are at that moment, and keeps nothing of a provider's.
- It drops a UNIT_PICK without this start's `nonce` and counts it for the AUDIT log as forged, as it does an OFFER,
  and a message with a listed extra missing or malformed as malformed, without content. A pick is a sheet on the
  user's screen, so only code in ATAK's process may open one.
- It answers at most 50 UNITs a second in all, and drops the rest for the rest of that second, counted once.
- It never sends the ORBAT, a mark or a position in a reply.

### What a provider must do with units

- Ask with a new token as `id` every time, take only the reply to its own call, and drop a reply whose `unit`, `path`,
  `sidc`, `up1` to `up8` or `setup` is malformed.
- Hold what it learned for one `setup`, and ask again when a reply names another, and on UNITS_CHANGED.
- Show a unit by its `path`, never by its id, and show an id it cannot resolve as not known rather than guess.
- Open a pick only on the user's tap, never on its own.

## Fires

ODMain carries requests for fires between soldiers and the family plugins that answer them, and carries the answers
back. It decides nothing about them: which plugins exist, what each can be asked, what a request says and what an
answer says are the plugins'. ODMain gives the frame (a button, a switch between the plugins, a sheet, the transport
on the fires feed and the asker's Inbox row) and fills none of it with its own choices.

| Name    | Value                                                                                                                                                                                                                                                            |
| ------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| value   | a plugin's word for an option, `[a-z0-9-]{1,16}`                                                                                                                                                                                                                 |
| options | 1 to 16 options, comma-separated, each `value:label`, the label a text of 1 to 16 characters with no `,` or `:`; a `*` before one value makes it the one chosen first, else the first is; a lone `*` as the first element (`*,a:A,b:B`) leaves none chosen first |
| state   | `rcv` (received), `acc` (accepted, and every step after it), `rej` (declined), `don` (done)                                                                                                                                                                      |
| line    | a text of 1 to 48 characters: the plugin's own words                                                                                                                                                                                                             |

### Asking

- **The target button.** ODMain puts a target button on ATAK's radial menu of an item that a live fires plugin takes:
  a point mark (`a-…`) whose identity a plugin's `ids` take, never this device's own marker, a TAK contact or a
  machine's track; and a drawn area, a closed drawing (`u-d-r`, `u-d-c-c`, `u-d-c-e`, or a closed `u-d-f`), when a
  plugin offered `areas=1`, and only if the identity ODMain reads from it, if any, is one its `ids` take. With no live
  fires plugin taking the item there is no button. It does not show while draw mode, the pen or one of ODMain's
  sheets is up.
- **The sheet.** The button opens ODMain's Request sheet over the map, titled `Request: ` and the item's name; a switch
  with one segment per live fires plugin that takes the item, by its label (`Indirect`, `Drones`, `Air`, as the plugins
  call themselves), in the order they first offered, the one used last chosen first (or the one that asked, with
  `P.FIRES_OPEN`); then what the chosen plugin says (`P.FIRES_FORM`): up to three choices, each a row of segments, or,
  with more than 4 options, one row naming the option chosen that opens the list of all its options, and a line; then
  Cancel and the strong Send. A switch with one plugin is that plugin's label as plain text, with no segment. A
  choice of one option is shown as plain text, the choice's label, `: ` and the option's label (`To: HQ`), and counts
  as chosen. A choice with none chosen first shows no segment chosen, or, past 4 options, the word `Choose` in the
  row, and Send stays off until every choice has a pick. Changing the segment asks the next plugin.
- **Send.** ODMain makes the request for the chosen plugin with the values chosen (`README.md`, Request fires) and
  sends it to the fires feed. Without a writable feed `FIRES` the sheet says so and Send is off. The name matches
  exactly first, else ignoring case; two feeds that differ only by case are two, and Send is off.

### `P.FIRES_OFFER`, provider to ODMain

`v`, `provider`, `label` (a text of 1 to 12 characters, the plugin's segment in the switch and its name on the
asker's row, e.g. `Drones`), `label_fi` (optional, the same in Finnish; ODMain shows the one matching its language),
`ids` (the identities of marks it takes, as for a hand-off offer, e.g. `hu`), `areas` (optional, `1`: it takes drawn
areas too), `nonce` and `key` (the provider's token, as BAR_OFFER). On each DISCOVER, as for OFFER. ODMain keeps at most
4 fires plugins. A repeat is free; an offer that changes `label` or `label_fi` is refused until the plugin withdraws.

### `P.FIRES_FORM`, ODMain to a provider

When the user opens the sheet or chooses the plugin's segment: `v`, `provider`, `key` (the provider's), `call` (a new
token), and the item as `P.HANDOFF` carries it: `uid`, `type`, `name`, `lat`, `lon` (a mark's point or an area's
centre), `g` (`area` for a drawn area), `own` (`1` when ODMain placed it on this device). A provider acts only on one
with its own `provider` and `key`.

### `P.FIRES_FORM.result`, provider to ODMain

Within 500 ms: `v`, `call`, `key`, and what the sheet shows under the switch: `f1` to `f3` (optional, each a choice's
label, a text of 1 to 16 characters) with `f1.opts` to `f3.opts` (its options), `line` (optional) and `send` (`on`, or
`off` with `why`, a text of 1 to 48 characters that the sheet shows in place of Send). Options that pass 64 characters
go on in `f1.opts2` to `f1.opts5` (and so for `f2` and `f3`): the list cut at commas into at most five parts in order,
each at most 64 characters, the commas at the cuts left out, and no part missing before one that is there. The
message still holds at most 16 extras. No answer in 500 ms, or a
malformed one, shows the plugin's segment with "No answer" and Send off.

### `P.FIRES_REQUEST`, ODMain to the provider asked

`v`, `provider`, `key` (that provider's), `id`, `t` (the uid of the mark or area), `g` (`area` for an area), `x` (the
values chosen, comma-separated, in the order of the choices; absent when the plugin showed none), `ts`, and when ODMain
knows them `by` (the asker's callsign, a text, from the request's author), `buid` (the asker's device uid, from the
request's author link: the sender's word, never proof, as `README.md` says of authors), `u` (the asker's unit, the request's `u`),
`name` (the mark's or area's name, a text), `lat` and `lon` (the request's point, six decimals) and `mine` (`1` when
this device asked). ODMain sends it only to the live plugin whose `provider` the request names, when the request first
reaches this device, made here or arrived from the fires feed, and again when that plugin offers anew, for every
request still open. A provider acts only on a FIRES_REQUEST with its own `provider` and `key`.

### `P.FIRES_STATUS`, provider to ODMain

`v`, `provider`, `nonce`, `id` (the request's id), `s` (a state) and `line`. ODMain answers the request on the
fires feed (`README.md`, the answer) and, when this device asked, shows it at once. A provider sends a status when its
users move the request on, never more than one a second for one request, and only as a legal next state: `rcv`, then
`acc` or `rej`, then from `acc` more `acc` steps and at last `don`; `rej` and `don` end it.

### `P.FIRES_ANSWER`, ODMain to the provider asked

`v`, `provider`, `key` (that provider's), `id` (the request's id), `s` (a state) and `line`: how a request this device
asked stands, as the asker's Inbox row shows it, in the grammars of FIRES_REQUEST and FIRES_STATUS. ODMain sends it only
for a request this device asked and holds, to the live plugin the request was asked of, and only with an answer it
holds: at once when an answer for the request was taken, from the fires feed or from a plugin on this device, and
again right after each FIRES_REQUEST it sends of that request, with the latest answer, because a plugin that started
later has lost it. It carries no position. A provider acts only on a FIRES_ANSWER with its own `provider` and `key`,
shows `s` and `line` to its users as it sees fit, and sends no FIRES_STATUS because of it.

### `P.FIRES_OPEN`, provider to ODMain

`v`, `provider`, `nonce` and `uid` (the item: a mark's or a drawn area's uid, the CoT uid grammar). The plugin asks
ODMain to open the Request sheet on that item, with the plugin's own segment chosen first, e.g. from a button on its
own pane. A plugin sends it only on the user's tap, never on its own. ODMain opens nothing, and says nothing, while
draw mode, the pen or one of its sheets is up, or for an item that is not on the map or that no live fires plugin
takes, as the target button does; with a `provider` that does not take the item, the sheet opens with the plugin used
last chosen.

### `P.MARK_OPEN`, provider to ODMain

`v`, `provider`, `nonce`, `call` (a token, new for every ask), `lat` and `lon` (WGS 84 decimal degrees, `-90`–`90` and
`-180`–`180`, plain digits with up to 6 places, as `P.HANDOFF` writes them) and `line` (a text of 1 to 48 characters).
The plugin asks ODMain to open its marker popup straight away at that point, e.g. what a drone sees: on the Enemy side,
on the type placed last there, with `line` under the popup's title, and the point as the MGRS the popup shows and the user
can change. ODMain draws the popup and places the mark; the plugin supplies the point and one line of words. A plugin
sends it only on the user's tap, never on its own. Place puts the mark straight at the point, with no draw mode. ODMain
opens nothing while draw mode, the pen or one of its sheets is up, and answers `busy`.

`hae` and `ce` are optional, and say what the plugin knows of the point: `hae` its height above the WGS 84 ellipsoid,
metres, `-14000`–`76000` (the heights ATAK holds valid), plain digits with up to 1 place; `ce` the radius of the circle
round the point that holds the true spot 9 times in 10, whole metres, `0`–`9999`, plain digits. The mark placed at the
point carries them as the `hae` and `ce` of its CoT point (`README.md`, Rule one), so a fire request made on that mark
carries the height. They belong to the plugin's point alone: a mark the user puts elsewhere, by an MGRS entered in the
popup or by a tap on the map, carries no `ce`, and ATAK's terrain height or none. The popup shows neither in words, so
the plugin says what the user should know in `line`, e.g. `From video, about 30 m`. Upright, the popup opens at the
bottom of the screen, and ODMain moves the map once so the point, with the circle of `ce` round it, fills the map above
the popup, at least 150 m across, or 600 m across without `ce`. Where the popup leaves the map no usable room, as its
wide form does on a phone's side, the map stays as it is. ODMain draws no circle; a plugin that wants one on the map
draws it. A `hae` or `ce` that is not as above is left out, counted for the AUDIT log without content, and the popup
opens without it, as it does on an ODMain that reads neither.

### `P.MARK_OPEN.result`, ODMain to every plugin

`v`, `call` and `state`: `placed`, with `uid` (the mark's) when the user placed one mark, and none when the kind has a
catalogue (a Position, a Route, a line or an area), even when what was placed is a single point, or several items; `cancelled`, when the user closed the popup with Cancel, ✕, Back or a pull
down; or `busy`. Exactly one result is sent for each ask ODMain read, and a popup that ODMain takes away answers as
`cancelled` unless it placed. Only the extras listed: never a position, and nothing of it is logged but the counts.

### `P.FIRES_WITHDRAW`, provider to ODMain

`v`, `provider` and `nonce`: the plugin takes no more requests, and its segment leaves the switch.

### What ODMain does with fires

- It drops a FIRES_OFFER, FIRES_STATUS, FIRES_OPEN, MARK_OPEN or FIRES_WITHDRAW without this start's `nonce` as forged, a FIRES_FORM.result
  without its call's `key` as forged, and any message with a listed extra missing or malformed as malformed, counted
  for the AUDIT log without content. A MARK_OPEN's malformed `hae` or `ce` alone is left out instead (`P.MARK_OPEN`).
- It shows nothing of its own in the sheet beyond its title (`Request: ` and the item's name), the switch, the word
  `Choose`, the line saying the feed is missing, and Cancel and Send; every choice and every word under the switch is
  the plugin's.
- It answers on the fires feed only for a request it holds, only as a legal next state, and at most one answer a
  second for one request; a status that breaks either is dropped and counted.
- On the asker's device the request is a row under the Inbox's Sent heading: the plugin's label, `: ` and the item's
  name, then the latest answer's `line`, or Sent until one comes, and Lapsed when no `acc` came within 120 minutes. A
  new answer makes the row unread once. A tap on the row flies to the mark or area.
- It never sends a plugin's `line` anywhere but in the answer, never reads meaning into `x`, and never shows a
  plugin's choices to another plugin.

### What a provider must do with fires

- Offer on each DISCOVER, and withdraw on stop.
- Answer every FIRES_FORM with its own `provider` and `key` within 500 ms, in its own words and the device's language.
- Take requests only from FIRES_REQUEST with its own `provider` and `key`, and read nothing else of a request.
- Send FIRES_STATUS only when its users move a request on, in its own words, never a position or a credential in the
  `line`.
- Take the answers to the requests its users asked only from FIRES_ANSWER with its own `provider` and `key`; it may
  come more than once for one request, and later answers replace earlier ones.

## Settings

A family plugin may have settings that hold for the whole operation and that only an admin may change, such as
whether its own quotas apply. ODMain carries them: the plugin offers each setting with its words and options, ODMain
shows it to admins in the admin section of its menu, publishes the value an admin picks inside its setup (`setup.md`,
`odmain_plugins`), and hands each plugin the values of the setup in use. ODMain decides nothing about a setting: its
name, its words, its options and what each means are the plugin's.

| Name    | Value                                                                                                                                  |
| ------- | -------------------------------------------------------------------------------------------------------------------------------------- |
| setting | a topic: the setting's name, e.g. `quotas`                                                                                             |
| value   | a plugin's word for an option, `[a-z0-9-]{1,16}`, as in Fires                                                                          |
| options | as in Fires, but 2 to 4 and never a lone `*`; the one chosen first is the plugin's default, which holds while the setup holds no value |

### `P.SETTING_OFFER`, provider to ODMain

`v`, `provider`, `setting`, `label` (a label: the setting's caption in the admin section, in the device's language,
e.g. `Drone quotas`), `opts` (its options, in the device's language), `nonce` and `key` (the provider's token, as
BAR_OFFER). One message per setting, on each DISCOVER. ODMain keeps at most 4 settings a provider and 8 in all. A
repeat is free; an offer that changes `label` or `opts` is refused until the plugin withdraws.

A setting whose value the plugin's own picker chooses, such as a chat, is a picked setting. It adds `pick` (`1`) and
`note` (a text, only with `pick=1`), and a plugin offers one only when the reply to its PING lists `pick` in `has`. With
`pick=1`, `opts` must be absent: the setting has no options and no default of ODMain's, and while the setup holds no
value, the plugin's own default holds. `pick=1` with `opts`, `pick` with another value, and `note` without `pick=1` are
malformed, and without `pick`, `opts` is required as before. `note` is the plugin's words for the value in use on this
phone, e.g. a chat's name. It may change without a WITHDRAW, and a changed `note` counts toward the 10 offers a minute;
`label` still cannot change until the plugin withdraws.

### `P.SETTING_WITHDRAW`, provider to ODMain

`v`, `provider` and `nonce`: the plugin's settings leave the admin section. Values the setup holds for them stay.

### `P.SETTING_PICK`, ODMain to the provider

`v`, `provider`, `key` (the provider's), `setting` and `call` (a new token). ODMain sends it when an admin taps the
Pick… chip of a picked setting. One pick call is live for a setting: a new tap replaces it. A provider acts only on one
with its own `provider` and `key`, for a setting it offered with `pick=1`, and opens its own picker.

### `P.SETTING_PICK.result`, provider to ODMain

`v`, `call`, `key`, `state` (`picked` or `cancel`) and, with `picked`, `value` (a value, `[a-z0-9-]{1,16}`) and `caption`
(a text of 1 to 24 characters, by the rule of `note`: what the plugin calls that value, e.g. a chat's name). `cancel`
ends the call.

### `P.SETTING`, ODMain to the provider

`v`, `provider`, `key` (the provider's), `setting`, `setup` (as in Units) and, when the setup in use holds a value for
that setting, `value`; without `value` the plugin's default holds. ODMain sends it for a setting when the provider
first offers it with a key, and for every setting a live provider offered when ODMain takes a new setup into use.

### What ODMain does with settings

- It drops a SETTING_OFFER or SETTING_WITHDRAW without this start's `nonce` as forged, and any message with a listed
  extra missing or malformed as malformed, counted for the AUDIT log without content. It takes at most 10
  SETTING_OFFERs a minute from a provider.
- It takes a SETTING_PICK.result only for the live pick call of a live picked setting, with that provider's `key`, within
  10 minutes of the tap. A result with a wrong `key` is counted as forged, one malformed as malformed, and any other is
  dropped, all without content. A `picked` result sets the admin draft's value for that setting, as one Undo step, as a
  tap on a segment does, and ODMain remembers `caption` for that value on this phone, in memory only, never published and
  never kept. Then the admin section draws again, if it is open.
- In the admin section, under the stale time, it shows each setting a live provider offered on this device, in the
  order first offered: its `label` over its options as segments, the option the draft holds chosen, else the
  default. A value the draft holds that is not among the options shows as one more segment, labelled with the value,
  until the admin picks another. A tap sets the draft's value for that setting, one undo step, and Publish carries it
  to every device. The draft keeps, as they are, values for settings no live provider offered on this device.
- For a picked setting it shows the `label` as the heading, then one row: what the draft holds, and the chips Pick… and,
  while the draft holds a value, Clear. The row reads the caption a pick on this phone returned for that value; else,
  when the draft's value is the value in use and the offer has a `note`, the `note`; else Set while there is a value;
  else Not set. Pick… sends SETTING_PICK. Clear removes the draft's line for that setting, as one Undo step.
- It hands a provider only the values of the setup in use, never an admin's draft, and never shows a provider's
  settings to another provider.

### What a provider must do with settings

- Offer each setting on each DISCOVER, and withdraw on stop.
- Act only on a SETTING with its own `provider` and `key`, for a setting it offered, whose `value` is absent or one of
  its options (for a picked setting, one it can resolve); ignore any other.
- For a picked setting, act only on a SETTING_PICK with its own `provider` and `key`, open its own picker, and answer once
  with `picked` and the `value` and `caption`, or `cancel`, within 10 minutes. Offer it with `pick=1` only while the
  reply to its PING lists `pick` in `has`.
- Hold its default until a SETTING says otherwise: without ODMain, or with a setup that holds no value, the default
  applies.
