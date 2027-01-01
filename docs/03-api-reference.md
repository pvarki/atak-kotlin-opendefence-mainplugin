---
title: API reference
nav_order: 4
---

# API reference

ODMain's in-ATAK API, version 1, for family plugins in the same ATAK. The [Overview](00-overview.md#words-used-here)
explains the words used here.

This page is a summary. The contract is [`contract/IN-ATAK.md`](../contract/IN-ATAK.md), in the same repository as
these docs, and `:core`'s tests are its executable fixtures (`HandoffApiTest`, `HandoffRegistryTest`, `MapMarkTest`,
`BarApiTest`, `BarRegistryTest`). If this page and the contract differ, the contract wins.

## Transport

- **Bus:** `AtakBroadcast`, inside ATAK's process only, never an Android system broadcast.
- **Actions:** each starts with `fi.opendefence.atak.main.api.`, written `P.` below. A reply goes to `<action>.result`.
- **Extras:** each is a String of at most 64 characters, with no control or format (bidi) characters. At most 16
  extras per message, and 20 in `P.HANDOFF`.
- **Reading:** a receiver reads only the extras listed for the message, by name, with `getStringExtra`. It ignores
  any other extra, and drops the whole message when a required extra is missing or a listed one is malformed.

## Versions

Every message carries `v`, the API version, `1` to `999` in ASCII digits with no leading zero.

- A new optional extra keeps `v`, since receivers ignore extras they do not know.
- A changed meaning bumps `v`.
- After a release bumps `v`, ODMain also accepts `v`−1 until its next minor version (`X.Y`). `P.PING.result` tells you
  its `vmin` and `v`.

## Tokens

Nothing on the bus identifies its sender, so assume any message may be forged. Three tokens let each side drop what it
did not ask for:

| Token   | Made by      | New                       | Echoed in                                                                               |
| ------- | ------------ | ------------------------- | --------------------------------------------------------------------------------------- |
| `nonce` | ODMain       | at each start             | `P.HANDOFF_OFFER`, `P.HANDOFF_WITHDRAW`, `P.BAR_OFFER`, `P.BAR_WITHDRAW`, `P.BAR_BADGE` |
| `key`   | the provider | at each start             | `P.HANDOFF`, `P.HANDOFF.result` and `P.BAR_TAP`                                         |
| `call`  | ODMain       | each hand-off and bar tap | `P.HANDOFF.result`                                                                      |

A token proves only that its sender reads the bus, which only code in ATAK's process can do. It never tells one plugin
from another, so it is not a secret from them. Take a `nonce` only from the reply to your own latest PING, never from
a DISCOVER, and never log a token.

## Grammars

| Name      | Value                                                                                                                                         |
| --------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| provider  | `[a-z][a-z0-9_]*(\.[a-z0-9_]+){2,}`, at most 48 characters, e.g. your package name                                                            |
| topic     | `[a-z][a-z0-9-]{0,15}`                                                                                                                        |
| label     | 1–24 characters of the Basic Multilingual Plane, with no `\|`, control or format characters                                                   |
| uid       | the CoT uid grammar, `[A-Za-z0-9._:-]{1,64}`                                                                                                  |
| token     | 32 lower-case hex characters from a cryptographic random source, e.g. a UUIDv4 without dashes                                                 |
| call      | a token, new for every hand-off and every tap on a bar button                                                                                 |
| ver       | `[0-9.+]{1,16}`, e.g. `1.0.0+261016`                                                                                                          |
| text      | 1–24 characters of the Basic Multilingual Plane, by the contract's text rule: nothing that hides, breaks a line or draws blank, and not blank |
| bar label | a text of 1–12 characters                                                                                                                     |
| icon      | provider, or provider and further `.`-separated `[a-z0-9_]+` parts; at most 64 characters                                                     |
| count     | `0`–`99` in ASCII digits, no leading zero                                                                                                     |

## Messages

| Action               | From → to           | What it does                         |
| -------------------- | ------------------- | ------------------------------------ |
| `P.PING`             | any plugin → ODMain | Asks whether ODMain is there         |
| `P.PING.result`      | ODMain → all        | Its versions, `nonce` and additions  |
| `P.HANDOFF_DISCOVER` | ODMain → all        | A cue to offer again                 |
| `P.HANDOFF_OFFER`    | provider → ODMain   | Offers one action (topic)            |
| `P.HANDOFF_WITHDRAW` | provider → ODMain   | Withdraws one topic, or all of them  |
| `P.HANDOFF`          | ODMain → providers  | Hands over the item the user tapped  |
| `P.HANDOFF.result`   | provider → ODMain   | Reports the hand-off's state         |
| `P.BAR_OFFER`        | provider → ODMain   | Offers one thumb bar button          |
| `P.BAR_WITHDRAW`     | provider → ODMain   | Takes its button off the bar         |
| `P.BAR_BADGE`        | provider → ODMain   | Sets the button's badge count        |
| `P.BAR_TAP`          | ODMain → provider   | Tells it the user tapped its button  |
| `P.UNIT`             | any plugin → ODMain | Asks about a unit of the ORBAT       |
| `P.UNIT.result`      | ODMain → all        | The unit's path, symbol and parents  |
| `P.UNIT_PICK`        | provider → ODMain   | Asks the user to pick a unit         |
| `P.UNIT_PICK.result` | ODMain → all        | The unit picked, or `cancel`, `busy` |
| `P.UNITS_CHANGED`    | ODMain → all        | The setup or My unit changed         |

### PING

`P.PING` carries `v` and `id`, `[A-Za-z0-9._-]{1,32}`: use a fresh token for every PING.

ODMain replies on `P.PING.result` with `v`, `vmin`, the same `id`, `ver` (ODMain's version), `nonce` and `has`. No
reply within 500 ms means ODMain is absent. ODMain answers any PING, so a PING proves nothing about its sender, and a reply
proves that code in ATAK's process answered only when its `id` was a fresh token. It never proves that ODMain
answered.

`has` lists the additions this ODMain takes, as lower-case words joined by `,` with no space, in this order:
`feed,pick`. Use `where=feed` in an OFFER only when it lists `feed`, and `pick=1` in a SETTING_OFFER only when it
lists `pick`; ignore a word you do not know. A reply without `has` lists none.

### HANDOFF_DISCOVER

ODMain sends `v`, `vmin` and `nonce` when it starts, when the ODMain menu (its settings pane) opens, after a missed
`open` that keeps the offer (the third miss in a row drops the offers and sends none), and with every tap on a bar
button. It is only a cue: if its `nonce` is the one you hold, offer and bar-offer; else PING, and offer with the
`nonce` of the reply.

### HANDOFF_OFFER

One message per topic.

| Extra      | Required | Value                                                                                                                                                                                    |
| ---------- | -------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `v`        | yes      | the version you speak                                                                                                                                                                    |
| `provider` | yes      | provider                                                                                                                                                                                 |
| `topic`    | yes      | topic                                                                                                                                                                                    |
| `label`    | yes      | label, e.g. `Drone task`                                                                                                                                                                 |
| `label_fi` | no       | the label in Finnish; ODMain shows the one matching its language                                                                                                                         |
| `app`      | yes      | your name as ODMain shows it, a label of at most 16 characters; never `ODMain` or `OpenDefence Main`                                                                                     |
| `symbol`   | yes      | a 20-digit APP-6D code that ODMain and ATAK draw, version `10` or `11`                                                                                                                   |
| `ids`      | yes      | the identities you take, as letters with no separator, each once, e.g. `hunf`: `h` hostile, `u` unknown, `n` neutral, `f` friend                                                         |
| `roles`    | no       | ATAK role names, each a label named once and spelt as ATAK spells it, comma-separated with no space around a comma; only these roles see the entry. A display filter, not access control |
| `ver`      | yes      | your version                                                                                                                                                                             |
| `nonce`    | yes      | ODMain's `nonce`, from the reply to your latest PING                                                                                                                                     |
| `key`      | yes      | your `key`, new at each start                                                                                                                                                            |
| `where`    | no       | `send`: a row in Send to…; `feed`: a check row there, that goes with a send to a feed; without it, a Hand to entry                                                                       |
| `any`      | no       | `1`, only with `where=send` or `where=feed`: every item Send to… lists, not only marks of `ids`                                                                                          |
| `note`     | no       | a text, only with `where=feed`: the line under the check row, e.g. the chat it links to                                                                                                  |

A Send to… row reads `<label>, <app>`, e.g. `Drone task, Drone`. Its caps, rates, nonce and label rules are a Hand to
entry's. A fires plugin offers with `P.FIRES_OFFER`, not here (Fires).

A feed row, `where=feed`, is a check row in Send to… for a plugin that acts on an item after the user sends it to a
feed, such as ODMatrix's Link in chat. A tap on the row only ticks it. When the user then sends the item to a feed
from that Send to…, ODMain hands the item to the plugin as it does for a Send to… row, with one more extra, `feed`
(HANDOFF). Offer it only when `has` lists `feed`. A feed row counts as a topic, and its `note` may change from one
OFFER to the next without a WITHDRAW; a changed `note` counts toward the offer rate.

ODMain drops an OFFER whole when `where` is anything but `send` or `feed`, when `any` is anything but `1`, when `any=1`
comes without a `where`, or when `note` is not a text or comes without `where=feed`.

### HANDOFF_WITHDRAW

`v`, `provider`, `nonce`, and `topic`. Without `topic`, it withdraws every topic of the provider.

### HANDOFF

ODMain sends it only after the user taps your entry. Act only on one with your own `provider` and `key`.

| Extra                     | Required | Value                                                                                                                                |
| ------------------------- | -------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| `v`                       | yes      | the version of the offer it answers                                                                                                  |
| `call`                    | yes      | call, new for every hand-off                                                                                                         |
| `provider`, `topic`       | yes      | from your offer                                                                                                                      |
| `key`                     | yes      | your `key`                                                                                                                           |
| `uid`                     | yes      | the item's uid                                                                                                                       |
| `type`                    | yes      | its CoT type, `[a-z](-[A-Za-z0-9]+)*`, e.g. `a-h-G-U-C-I`                                                                            |
| `sidc`                    | no       | its 20-digit APP-6D code, in version `10` whatever version that holds                                                                |
| `name`                    | no       | its name, a text                                                                                                                     |
| `lat`, `lon`              | yes      | WGS 84 decimal degrees with 6 places, `-90`–`90` and `-180`–`180`                                                                    |
| `hae`                     | no       | height above the ellipsoid, metres with 1 place, `-100000`–`100000`                                                                  |
| `ce`                      | no       | circular error, metres with 1 place, `0`–`100000`                                                                                    |
| `time`                    | yes      | when the item was observed, epoch milliseconds, never later than when ATAK took it in; an edit keeps it                              |
| `own`                     | yes      | `1` if ODMain placed it on this device, else `0`; a hint, not proof                                                                  |
| `owner`, `unit`, `n`, `a` | no       | the mark's owner callsign (a text), ORBAT unit (`[A-Za-z0-9._-]{1,32}`), count (`1`–`999`) and activity (`mov`, `sta`, `dig`, `fir`) |
| `feed`                    | no       | only for a `where=feed` offer: the name of the feed the item was sent to, as Data Sync lists it (at most 64 characters, no `\|`)     |

It is the item as the user saw it at the tap. ODMain hands an item it reads no identity from, such as most `b-m-p-…`
points, a drawing, a range and bearing line or a route, only to a `where=send` offer with `any=1`. For an item that is
not a point, `lat` and `lon` are the centre of its bounds, and `sidc`, `hae` and `ce` are absent.

A feed row's hand-off comes once ODMain has handed the item to Data Sync, so `feed` says where the item was sent, never
that it arrived. With every optional extra a hand-off has 20 extras, the most it ever has.

### HANDOFF.result

`v`, plus `call` and `key` from the hand-off, and `state`:

| State     | Meaning                                             |
| --------- | --------------------------------------------------- |
| `open`    | your screen is up; reply within 3 s of the hand-off |
| `cancel`  | the user closed it without sending                  |
| `sent`    | the user sent, and you confirmed it on screen       |
| `refused` | you will not act on this item                       |

ODMain takes each state once per call. `cancel`, `sent` and `refused` end the call, and `refused` may come without
`open`. A `sent` on a `where=send` or `where=feed` row is a share: ODMain does not record the item as handed on. ODMain tells the user
when you reply `refused`, or when your offer goes before `open`.

### BAR_OFFER

One button per provider, on ODMain's thumb bar in the map's bottom-left corner: the Inbox above and, below it, the
family plugins' buttons, ordered by provider id, then ODMain's Markers. Where two rows do not fit, the Inbox joins the
bottom row's left end. The bar hides while ODMain has the screen: while it places a mark, draws a line or an area, sets
a firing area or shows one of its sheets.

ODMain draws the picture ATAK already holds for your own toolbar item, tinted white; you never send an image. So add
your toolbar item before you offer, and keep it while the offer is live.

| Extra      | Required | Value                                                                                    |
| ---------- | -------- | ---------------------------------------------------------------------------------------- |
| `v`        | yes      | the version you speak                                                                    |
| `provider` | yes      | provider                                                                                 |
| `topic`    | yes      | topic, naming the button in BAR_WITHDRAW, BAR_BADGE and BAR_TAP                          |
| `label`    | yes      | bar label, shown under the icon, e.g. `Chat`                                             |
| `label_fi` | no       | the bar label in Finnish; ODMain shows the one matching its language                     |
| `app`      | yes      | as in HANDOFF_OFFER                                                                      |
| `icon`     | yes      | icon: the identifier of your own ATAK toolbar item (`ToolbarItem.Builder.setIdentifier`) |
| `ver`      | yes      | your version                                                                             |
| `nonce`    | yes      | ODMain's `nonce`, from the reply to your latest PING                                     |
| `key`      | yes      | your `key`, as in HANDOFF_OFFER; ODMain echoes it in every BAR_TAP                       |

ODMain refuses a button whose `label` or `label_fi` reads as a name ODMain reserves (Friendly, Omat, Observations,
Havainnot, Inbox, Saapuneet, Markers, Merkit, Enemy, Vihollinen, ODMain, OpenDefence Main), compared as `app` is; whose
`icon` is one of ODMain's toolbar items, or one ATAK still holds no picture for 3 s after the offer; and one of a
provider that already has a button, when 5 are on the bar, or when the bar, upright, would no longer sit flush
beside ATAK's position readout with it.

### BAR_WITHDRAW

`v`, `provider`, `nonce`, and `topic`. Without `topic`, it takes every button of the provider off the bar.

### BAR_BADGE

`v`, `provider`, `topic`, `nonce` and `count`, the number in the button's red badge, `0` for none. Send it after each
BAR_OFFER if it is not `0`, and whenever it changes, at most once a second. ODMain keeps no count across a
BAR_WITHDRAW or its own restart.

### BAR_TAP

ODMain sends `v`, the version of the offer, `provider`, `topic`, `key` and `call` when the user taps your button. It
carries nothing of the map and needs no reply. Act only on one with your own `provider` and `key`, then open your own
UI. With each tap ODMain also sends a DISCOVER: answer it with your BAR_OFFER at once, never debounced. A tap with no
BAR_OFFER or BAR_BADGE of the button within 3 s is a miss, and 3 in a row take the button off the bar until you offer
again.

### Units

A family plugin asks ODMain about the units of its ORBAT instead of keeping units of its own: a unit's designation path
and symbol, the units above it, this device's My unit, and the user's pick in ODMain's unit picker. The ids are the
`u` that marks carry. ODMain answers at most 50 questions a second and never sends the ORBAT. The extras, replies and
rules are in [`contract/IN-ATAK.md`](../contract/IN-ATAK.md#units); its fixtures are `UnitApiTest`.

### Fires

A fires plugin, such as a drone or an indirect fires plugin, offers to ODMain with its label, the identities of the marks
it takes and whether it takes drawn areas. ODMain shows the plugins that take an item as the segments of the Request
sheet's switch, asks the chosen one what the sheet shows under it (`P.FIRES_FORM`, answered by `P.FIRES_FORM.result`
within 500 ms: up to three choices, each 1 to 16 options (more than 4 show as one row that opens a list), a line, and whether Send is on), makes the request for that plugin
alone with the values chosen, sends `P.FIRES_REQUEST` to it, and carries its `P.FIRES_STATUS` answers back. ODMain offers no
choice, kind of request or word of its own: what a request asks, what its values mean and what an answer says are the
plugin's. ODMain carries the answer on the `FIRES` feed, as an item of its own that a plugin reads with `getMetaString`
under `odmain.ans.` keys, and shows the asker the request's progress under the Inbox's Sent heading, headed by the plugin's
label. The messages are `P.FIRES_OFFER`, `P.FIRES_FORM`, `P.FIRES_FORM.result`, `P.FIRES_REQUEST`, `P.FIRES_STATUS`, `P.FIRES_OPEN`
(a plugin asks ODMain to open the sheet on an item) and `P.FIRES_WITHDRAW`; ODMain keeps at most 4 plugins. The extras, replies and rules are in
[`contract/IN-ATAK.md`](../contract/IN-ATAK.md#fires), and the answer's wire in
[`contract/README.md`](../contract/README.md#the-answer); the fixtures are `FiresApiTest` and `FiresRegistryTest`.

### Settings

A family plugin may have a setting that holds for the whole operation and that only an admin may change, such as whether
its quotas apply. The plugin offers it with its own words and 2 to 4 options, one of them its default. ODMain shows it to
admins in the admin section, publishes the value the admin picks inside the setup and tells each plugin the value of the
setup in use. ODMain decides nothing about a setting: its name, words, options and meaning are the plugin's. A plugin keeps
its default until a `P.SETTING` says otherwise. ODMain keeps at most 4 settings for a plugin and 8 in all.

- `P.SETTING_OFFER`, provider → ODMain: one setting, with its `setting` name, `label`, `opts`, `nonce` and `key`.
- `P.SETTING_WITHDRAW`, provider → ODMain: the plugin's settings leave the admin section; the values the setup holds stay.
- `P.SETTING`, ODMain → provider: the `setting`, the `setup` in use and, when the setup holds one, the `value`.

A setting whose value the plugin's own picker chooses, such as a chat, is a picked setting: `pick=1` in its offer, with
no `opts`, and a `note` of the plugin's words for the value in use. Offer one only when `has` lists `pick`. Its row in
the admin section has the chips Pick… and Clear:

- `P.SETTING_PICK`, ODMain → provider: an admin tapped Pick…; open your own picker. It carries `provider`, `key`,
  `setting` and a new `call`.
- `P.SETTING_PICK.result`, provider → ODMain: `call`, `key` and `state`, `picked` with a `value` and a `caption` (a
  text like `note`, e.g. the chat's name), or `cancel`. ODMain takes it only for the live call, within 10 minutes of the tap, and
  sets the admin's draft to the `value`.

The extras and rules are in [`contract/IN-ATAK.md`](../contract/IN-ATAK.md#settings), and the setup's section in
[`contract/setup.md`](../contract/setup.md); the fixtures are `SettingsApiTest` and `SettingsRegistryTest`.

### Requests

ODMain's Request puts a request on the map as a point of its own, uid `odmain-req-<id>`, and keeps what its
`<__odmain k="req">` detail says on that item, which a plugin reads with `getMetaString` and never from the XML. The
request's point, the mark's or the centre of the area, is not a mark: it has no Inbox row, alert or label line of
ODMain's. `P.FIRES_REQUEST` carries `g=area` and the values the same way. The wire is in
[`contract/README.md`](../contract/README.md#request-fires).

| Key                 | Value                                                                           |
| ------------------- | ------------------------------------------------------------------------------- |
| `odmain.req.k`      | `req`: set only on a request's item                                             |
| `odmain.req.id`     | the request id, `[A-Za-z0-9._-]{1,32}`                                          |
| `odmain.req.r`      | the topic, `fires`                                                              |
| `odmain.req.t`      | the uid of the mark or the drawn area it is about                               |
| `odmain.req.g`      | `area` when `odmain.req.t` is a drawn area; absent for a mark                   |
| `odmain.req.to`     | the fires plugin asked: its provider                                            |
| `odmain.req.x`      | its sheet's values, comma-separated; absent when it showed none                 |
| `odmain.req.ts`     | when it was asked, epoch seconds; absent when the copy's was outside its window |
| `odmain.local.sent` | this copy's CoT time, epoch milliseconds                                        |

Only a well-formed request is kept; a malformed one is dropped whole and counted in ODMain's AUDIT log.

## What ODMain shows, and when

- **Hand to entry:** in Send to… and on the Inbox's card, for a point mark with a valid uid that is not the user's own
  marker or a TAK contact, for a live offer without `where` whose `ids` take the mark's identity.
- **Send to… row:** on an item with a valid uid that is a point (`a-…`, `b-m-p-…`), a drawing (`u-d-…`), a range and
  bearing line (`u-rb-a`) or a route (`b-m-r`), never on the user's own marker, a TAK contact or a machine's track (an
  `a-…` whose `how` starts `m-`). An offer with `any=1` is a row on every such item; one without it only on point marks
  whose identity its `ids` take.
- **Target button:** on the radial menu of a point mark (`a-…`) whose identity a live fires plugin's `ids` take, never
  the user's own marker, a TAK contact or a machine's track; and of a closed drawing (`u-d-r`, `u-d-c-c`, `u-d-c-e`, a
  closed `u-d-f`) when a plugin offered `areas=1` and, if ODMain reads an identity from it, its `ids` take it. With no
  such plugin there is no button. It opens the Request sheet.
- **Feed row:** a check row in Send to… for one item, after Role ›, for a live `where=feed` offer that takes the item by
  the rule of a `where=send` row, and only while a feed row in that sheet is open. A tap ticks it, or
  unticks it, and sends nothing; one is ticked at most. Sending the item to a feed from that Send to… then hands it to the
  ticked row, with `feed`.
- **Every entry and row:** only when `roles`, if given, hold this device's role. The radial buttons, Hand to entries
  and Send to… rows never show while ODMain has the screen: its draw mode (placing a mark), its pen (drawing a line
  or an area), its firing-area editor, or one of its sheets. ODMain never acts on an offer without a tap.

## Limits

| Limit            | Value                                                                                                     |
| ---------------- | --------------------------------------------------------------------------------------------------------- |
| Providers        | 4                                                                                                         |
| Topics           | 4 per provider, 8 in all                                                                                  |
| Offer rate       | more than 10 new or changed OFFERs a minute from one provider are ignored for the rest of that minute     |
| Fixed per topic  | `label`, `label_fi` and `symbol` hold until WITHDRAW; a feed row's `note` may change                      |
| Calls in flight  | one per mark, until `open`, a final state or 3 s                                                          |
| Missed `open`    | after 3 in a row, ODMain drops the provider's offers until it offers again; any result clears the count   |
| Bar buttons      | 5, one per provider                                                                                       |
| Bar offer rate   | more than 10 new or changed BAR_OFFERs a minute from one provider are ignored for the rest of that minute |
| Badge rate       | more than 60 changes of count a minute are ignored for the rest of that minute                            |
| Fixed per button | `label`, `label_fi` and `icon` hold until BAR_WITHDRAW                                                    |
| Missed taps      | after 3 in a row, ODMain takes the button off the bar until it offers again                               |

ODMain drops an OFFER, WITHDRAW, BAR_OFFER, BAR_WITHDRAW or BAR_BADGE without this start's `nonce`, and a result
without its call's `key`, and counts each as forged in its AUDIT log (security events, in logcat), without content. It
checks the `nonce` before any limit, so a forged offer takes no room. An offer outside ODMain's `vmin`–`v` is ignored
and counted in the AUDIT log, without content; the user is not told.

## Inbox posts

`P.INBOX_POST` and `P.INBOX_CLEAR` put a family plugin's own rows in ODMain's Inbox, and `P.INBOX_READY` and
`P.INBOX_OPEN` answer them, all in [`contract/in-atak/inbox-v1.md`](../contract/in-atak/inbox-v1.md). ODMain's compiled
table of sources holds UAVOps (`fi.opendefence.atak.uavops`, Drones, Lennokit in Finnish), and a post or clear from any
other source, or without this start's `nonce`, is dropped and counted in the AUDIT log. ODMain sends READY once at
start, and OPEN to the source only after the user taps its row.
A post may carry a `tone` (`urgent`, `missing`, `change` or `done`). It changes only how the row looks, with a stripe and a
faint tint in ODMain's own colours; the badge, the banner and `urgent` stay as they are. Any other value drops the post.
