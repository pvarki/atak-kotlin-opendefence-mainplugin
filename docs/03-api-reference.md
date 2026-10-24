---
title: API reference
nav_order: 4
---

# API reference

ODMain's in-ATAK API, version 1, for family plugins in the same ATAK. It is unreleased and may still change.

This page is a summary. The contract is `contract/IN-ATAK.md` in the ODMain repo, and `:core`'s tests are its
executable fixtures (`HandoffApiTest`, `HandoffRegistryTest`, `MapMarkTest`). If this page and the contract differ,
the contract wins.

## Transport

- **Bus:** `AtakBroadcast`, inside ATAK's process only, never an Android system broadcast.
- **Actions:** each starts with `fi.opendefence.atak.main.api.`, written `P.` below. A reply goes to `<action>.result`.
- **Extras:** each is a String of at most 64 characters, with no control or format (bidi) characters. At most 16
  extras per message, and 20 in `P.HANDOFF`.
- **Reading:** a receiver reads only the extras listed for the message, by name, with `getStringExtra`. It ignores
  any other extra, and drops the whole message when a listed extra is missing or malformed.

## Versions

Every message carries `v`, the API version, `1` to `999` in ASCII digits with no leading zero.

- A new optional extra keeps `v`, since receivers ignore extras they do not know.
- A changed meaning bumps `v`.
- ODMain accepts `v` and `v`−1 for one release train. `P.PING.result` tells you its `vmin` and `v`.

## Tokens

Nothing on the bus identifies its sender, so assume any message may be forged. Two tokens let each side drop what it
did not ask for:

| Token   | Made by      | New           | Echoed in                                  |
| ------- | ------------ | ------------- | ------------------------------------------ |
| `nonce` | ODMain       | at each start | `P.HANDOFF_OFFER` and `P.HANDOFF_WITHDRAW` |
| `key`   | the provider | at each start | `P.HANDOFF` and `P.HANDOFF.result`         |
| `call`  | ODMain       | each hand-off | `P.HANDOFF.result`                         |

A token proves only that its sender reads the bus, which only code in ATAK's process can do. It never tells one plugin
from another, so it is not a secret from them. Take a `nonce` only from the reply to your own latest PING, never from
a DISCOVER, and never log a token.

## Grammars

| Name     | Value                                                                                         |
| -------- | --------------------------------------------------------------------------------------------- |
| provider | `[a-z][a-z0-9_]*(\.[a-z0-9_]+){2,}`, at most 48 characters, e.g. your package name            |
| topic    | `[a-z][a-z0-9-]{0,15}`                                                                        |
| label    | 1–24 characters, with no `\|`, control or format characters                                   |
| uid      | the CoT uid grammar, `[A-Za-z0-9._:-]{1,64}`                                                  |
| token    | 32 lower-case hex characters from a cryptographic random source, e.g. a UUIDv4 without dashes |
| call     | a token, new for every hand-off                                                               |
| ver      | `[0-9.+]{1,16}`, e.g. `1.0.0+261016`                                                          |

## Messages

| Action               | From → to           | What it does                          |
| -------------------- | ------------------- | ------------------------------------- |
| `P.PING`             | any plugin → ODMain | Asks whether ODMain is there          |
| `P.PING.result`      | ODMain → all        | Its versions and this start's `nonce` |
| `P.HANDOFF_DISCOVER` | ODMain → all        | A cue to offer again                  |
| `P.HANDOFF_OFFER`    | provider → ODMain   | Offers one action (topic)             |
| `P.HANDOFF_WITHDRAW` | provider → ODMain   | Withdraws one topic, or all of them   |
| `P.HANDOFF`          | ODMain → providers  | Hands over the item the user tapped   |
| `P.HANDOFF.result`   | provider → ODMain   | Reports the hand-off's state          |

### PING

`P.PING` carries `v` and `id`, `[A-Za-z0-9._-]{1,32}`: use a fresh token for every PING.

ODMain replies on `P.PING.result` with `v`, `vmin`, the same `id`, `ver` (ODMain's version) and `nonce`. No reply
within 500 ms means ODMain is absent. ODMain answers any PING, so a PING proves nothing about its sender, and a reply
proves that code in ATAK's process answered only when its `id` was a fresh token. It never proves that ODMain
answered.

### HANDOFF_DISCOVER

ODMain sends `v`, `vmin` and `nonce` when it starts, when the ODMain menu (its settings pane) opens, and after a
missed `open` that keeps the offer; the third miss in a row drops the offers and sends none. It is only a
cue: if its `nonce` is the one you hold, offer; else PING, and offer with the `nonce` of the reply.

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
| `symbol`   | yes      | a 20-digit APP-6D code that ODMain and ATAK draw                                                                                                                                         |
| `ids`      | yes      | the identities you take, as letters with no separator, each once, e.g. `hunf`: `h` hostile, `u` unknown, `n` neutral, `f` friend                                                         |
| `roles`    | no       | ATAK role names, each a label named once and spelt as ATAK spells it, comma-separated with no space around a comma; only these roles see the entry. A display filter, not access control |
| `ver`      | yes      | your version                                                                                                                                                                             |
| `nonce`    | yes      | ODMain's `nonce`, from the reply to your latest PING                                                                                                                                     |
| `key`      | yes      | your `key`, new at each start                                                                                                                                                            |
| `where`    | no       | `send`: a row in Send to…; without it, a HAND TO card                                                                                                                                    |
| `any`      | no       | `1`, only with `where=send`: every item Send to… lists, not only marks of `ids`                                                                                                          |

A Send to… row reads `<label> · <app>`, e.g. `To Element · ODMatrix`.

ODMain drops an OFFER whole when `where` is anything but `send`, when `any` is anything but `1`, or when `any=1`
comes without `where=send`.

### HANDOFF_WITHDRAW

`v`, `provider`, `nonce`, and `topic`. Without `topic`, it withdraws every topic of the provider.

### HANDOFF

ODMain sends it only after the user taps your entry. Act only on one with your own `provider` and `key`.

| Extra                     | Required | Value                                                                                                                                 |
| ------------------------- | -------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| `v`                       | yes      | the version of the offer it answers                                                                                                   |
| `call`                    | yes      | call, new for every hand-off                                                                                                          |
| `provider`, `topic`       | yes      | from your offer                                                                                                                       |
| `key`                     | yes      | your `key`                                                                                                                            |
| `uid`                     | yes      | the item's uid                                                                                                                        |
| `type`                    | yes      | its CoT type, `[a-z](-[A-Za-z0-9]+)*`, e.g. `a-h-G-U-C-I`                                                                             |
| `sidc`                    | no       | its 20-digit APP-6D code                                                                                                              |
| `name`                    | no       | its name, a label                                                                                                                     |
| `lat`, `lon`              | yes      | WGS 84 decimal degrees with 6 places, `-90`–`90` and `-180`–`180`                                                                     |
| `hae`                     | no       | height above the ellipsoid, metres with 1 place, `-100000`–`100000`                                                                   |
| `ce`                      | no       | circular error, metres with 1 place, `0`–`100000`                                                                                     |
| `time`                    | yes      | when the item was last updated, epoch milliseconds                                                                                    |
| `own`                     | yes      | `1` if ODMain placed it on this device, else `0`; a hint, not proof                                                                   |
| `owner`, `unit`, `n`, `a` | no       | the mark's owner callsign (a label), ORBAT unit (`[A-Za-z0-9._-]{1,32}`), count (`1`–`999`) and activity (`mov`, `sta`, `dig`, `fir`) |

It is the item as the user saw it at the tap. ODMain hands an item it reads no identity from, such as most `b-m-p-…`
points, a drawing, a range and bearing line or a route, only to a `where=send` offer with `any=1`. For an item that is
not a point, `lat` and `lon` are the centre of its bounds, and `sidc`, `hae` and `ce` are absent.

### HANDOFF.result

`v`, plus `call` and `key` from the hand-off, and `state`:

| State     | Meaning                                             |
| --------- | --------------------------------------------------- |
| `open`    | your screen is up; reply within 3 s of the hand-off |
| `cancel`  | the user closed it without sending                  |
| `sent`    | the user sent, and you confirmed it on screen       |
| `refused` | you will not act on this item                       |

ODMain takes each state once per call. `cancel`, `sent` and `refused` end the call, and `refused` may come without
`open`. A `sent` on a `where=send` row is a share: ODMain does not record the item as handed on. ODMain tells the user
when you reply `refused`, or when your offer goes before `open`.

## What ODMain shows, and when

- **HAND TO card:** on a point mark with a valid uid that is not the user's own marker or a TAK contact, for a live offer without
  `where` whose `ids` take the mark's identity.
- **Send to… row:** on an item with a valid uid that is a point (`a-…`, `b-m-p-…`), a drawing (`u-d-…`), a range and
  bearing line (`u-rb-a`) or a route (`b-m-r`), never on the user's own marker, a TAK contact or a machine's track (an
  `a-…` whose `how` starts `m-`). An offer with `any=1` is a row on
  every such item; one without it only on point marks whose identity its `ids` take.
- **Both:** only when `roles`, if given, hold this device's role, and never while ODMain's draw mode or pen is active.
  ODMain never acts on an offer without a tap.

## Limits

| Limit           | Value                                                                                                   |
| --------------- | ------------------------------------------------------------------------------------------------------- |
| Providers       | 4                                                                                                       |
| Topics          | 4 per provider, 8 in all                                                                                |
| Offer rate      | more than 10 new or changed OFFERs a minute from one provider are ignored for the rest of that minute   |
| Fixed per topic | `label`, `label_fi` and `symbol` hold until WITHDRAW                                                    |
| Calls in flight | one per mark, until `open`, a final state or 3 s                                                        |
| Missed `open`   | after 3 in a row, ODMain drops the provider's offers until it offers again; any result clears the count |

ODMain drops an OFFER or WITHDRAW without this start's `nonce`, and a result without its call's `key`, and counts each
as forged in its AUDIT log, without content. It checks the `nonce` before any limit, so a forged offer takes no room.
An offer outside ODMain's `vmin`–`v` is ignored and counted in the AUDIT log, without content; the user is not told.

## Coming later: Inbox posts

Family plugins will put their own rows in ODMain's Inbox with `P.INBOX_POST` and `P.INBOX_CLEAR`. It is specified in
`contract/in-atak/inbox-v1.md` but not built: ODMain opens it with its first Inbox provider.
