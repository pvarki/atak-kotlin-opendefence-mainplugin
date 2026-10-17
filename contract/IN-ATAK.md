# ODMain in-ATAK API

How a family plugin in the same ATAK works with ODMain: it offers to act on a mark, and ODMain hands it the mark
when the user taps. Version 1, unreleased. `:core`'s tests are the executable fixtures
(`core/src/test/kotlin/…/handoff/HandoffApiTest.kt`, `…/handoff/HandoffRegistryTest.kt`).

ODMain shows one entry point and hands over a snapshot of the mark. Everything after that is the provider's: its
sheet, its Send, its wire format, its audience and its signing. ODMain never parses, stores, relays or sends a
provider's data, and sends no CoT for a hand-off. A provider's rows in ODMain's Inbox are in `in-atak/inbox-v1.md`.

## Transport

- `AtakBroadcast` inside ATAK's process only, never an Android system broadcast. Actions start with
  `fi.opendefence.atak.main.api.`, written `P.` below; a reply goes to `<action>.result`.
- Every extra is a String of at most 64 characters, with no control or format (bidi) characters. A sender puts at
  most 16 extras in a message, and at most 20 in `P.HANDOFF`.
- Every message carries `v`, the API version: `1` to `999` in ASCII digits.
- A receiver reads only the extras listed for the message, with `getStringExtra`. It never reads a Parcelable or
  Serializable extra and never walks the Bundle, so it ignores any other extra. A message with a listed extra
  missing or malformed is dropped whole, never half-applied.
- A new optional extra keeps `v`, since receivers ignore it; a changed meaning bumps `v`. ODMain accepts `v` and
  `v`−1 for one release train.
- ATAK copies broadcasts to its metrics receivers while recording, so extras never carry keys, tokens, credentials
  or message content. A position is fine: code in ATAK's process can read the map anyway.

## Grammars

| Name     | Value                                                                                        |
| -------- | -------------------------------------------------------------------------------------------- |
| provider | `[a-z][a-z0-9_]*(\.[a-z0-9_]+){2,}`, at most 48 characters, e.g. the provider's package name |
| topic    | `[a-z][a-z0-9-]{0,15}`                                                                       |
| label    | 1–24 characters, no `\|`, control or format characters                                       |
| uid      | the CoT uid grammar `[A-Za-z0-9._:-]{1,64}`                                                  |
| call     | 32 lower-case hex characters                                                                 |
| ver      | `[0-9.+]{1,16}`, e.g. `1.0.0+261016`                                                         |

## `P.HANDOFF_DISCOVER`, ODMain to all

`v`, the highest version ODMain speaks, and `vmin`, the lowest. Sent when ODMain starts, when its menu opens and after
a miss that keeps the offer.

## `P.HANDOFF_OFFER`, provider to ODMain

One message per topic.

| Extra      | Required | Value                                                                                 |
| ---------- | -------- | ------------------------------------------------------------------------------------- |
| `v`        | yes      | the version the provider speaks                                                       |
| `provider` | yes      | provider                                                                              |
| `topic`    | yes      | topic                                                                                 |
| `label`    | yes      | label, e.g. `Drone task`                                                              |
| `label_fi` | no       | label in Finnish; ODMain shows the one matching its language                          |
| `app`      | yes      | label of at most 16 characters: the name ODMain shows for the provider                |
| `symbol`   | yes      | a 20-digit APP-6D code that ODMain and ATAK draw                                      |
| `ids`      | yes      | the identities it takes, each once: `h` hostile, `u` unknown, `n` neutral, `f` friend |
| `roles`    | no       | comma-separated ATAK role names, each a label; only these roles see the entry         |
| `ver`      | yes      | the provider's version                                                                |

`roles` names each role once, as ATAK spells it, with no space around a comma. It only gates what ODMain shows; it is
not access control.

## `P.HANDOFF_WITHDRAW`, provider to ODMain

`v`, `provider`, and `topic`; without `topic`, every topic of the provider.

## `P.HANDOFF`, ODMain to providers

Sent only after the user taps ODMain's entry. A provider ignores a `provider` that is not its own.

| Extra                     | Required | Value                                                                     |
| ------------------------- | -------- | ------------------------------------------------------------------------- |
| `v`                       | yes      | the version of the offer it answers                                       |
| `call`                    | yes      | call, new for every hand-off                                              |
| `provider`, `topic`       | yes      | from the offer                                                            |
| `uid`                     | yes      | uid of the mark                                                           |
| `type`                    | yes      | its CoT type, `[a-z](-[A-Za-z0-9]+)*`, e.g. `a-h-G-U-C-I`                 |
| `sidc`                    | no       | its 20-digit APP-6D code, from `<__milicon>`                              |
| `name`                    | no       | its name, a label                                                         |
| `lat`, `lon`              | yes      | WGS 84 decimal degrees with 6 places, `-90`–`90` and `-180`–`180`         |
| `hae`                     | no       | height above the ellipsoid, metres with 1 place, `-100000`–`100000`       |
| `ce`                      | no       | circular error, metres with 1 place, `0`–`100000`                         |
| `time`                    | yes      | when the mark was last updated, epoch milliseconds                        |
| `own`                     | yes      | `1` if ODMain placed it on this device since ODMain started, else `0`     |
| `owner`, `unit`, `n`, `a` | no       | `o`, `u`, `n` and `a` of its `<__odmain>` detail, validated (`README.md`) |

This is the mark as the user saw it at the tap. Its uid proves nothing about who placed it: any enrolled user can
reuse a uid (spike S0-3). So `own` is a hint, not proof: ODMain never takes it from the sender's `parent_uid` or
`owner`, but a reused uid can still change a mark this device placed.

## `P.HANDOFF.result`, provider to ODMain

`v`, `call` from the hand-off, and `state`:

- `open`: the provider's sheet is up;
- `cancel`: the user closed it without sending;
- `sent`: the user sent, and the provider confirmed it on screen;
- `refused`: the provider will not act on this mark.

ODMain takes each state once per call, and only for a call it issued. `cancel`, `sent` and `refused` end the call.

## `P.PING`, any plugin to ODMain

`v` and `id`, `[A-Za-z0-9._-]{1,32}`. ODMain replies to `P.PING.result` with `v`, `vmin`, the same `id` and `ver`,
ODMain's version. No reply within 500 ms means ODMain is absent.

## What ODMain does

- It shows an entry only for a point mark with a valid uid that is neither this device's own marker nor a TAK
  contact, and only for a live offer whose `ids` take the mark's identity and whose `roles`, if any, hold this
  device's role. Nothing is offered while draw mode or the pen is active.
- It never acts on an offer without a tap.
- It keeps at most 4 providers, 4 topics each and 8 in all. A repeat of an offer it holds is free; it ignores more
  than 10 other OFFERs a minute from one provider for the rest of that minute. The `label`, `label_fi` and `symbol`
  of a provider's topic hold until WITHDRAW: an OFFER that changes them is refused, and any other change updates the
  offer in place.
- It keeps one call in flight per mark, until `open`, a final state or 3 s. No `open` within 3 s is a miss: ODMain
  sends DISCOVER again and keeps the offer. After 3 misses in a row it drops the provider's offers, and that miss
  sends no DISCOVER; any result clears the count, and any later OFFER brings the offer back, such as the reply to the
  DISCOVER sent when the menu opens.
- It tells the user when a provider replies `refused`, or loses the offer before `open`.
- It ignores an offer outside `vmin`–`v`, and tells the user which side needs an update.

## What a provider must do

- OFFER at start and on every DISCOVER; WITHDRAW on stop.
- Reply `open` within 3 s of a hand-off, or `refused`.
- Show the snapshot's target block first, in the same layout and words as ODMain's chooser, and act on the snapshot.
- Make the user choose when the live mark has moved more than 50 m since the tap; block Send while the mark is gone
  or its identity is no longer taken.
- Put Send on the right, strong, ignoring taps for its first 500 ms and disabled at the first tap, with Cancel apart
  from it. A touch outside never closes a sheet that can send. Confirm every send on screen.
- On a second hand-off for a mark that already has an open request, open that request, never a blank form.
- Add no radial button or after-place entry of its own while ODMain answers PING.
- Follow `FAMILY-LOOK.md`, including the 45 % dim behind a sheet.
- Read only the extras listed here and ignore any other, so that an optional extra added later keeps `v`.
- Validate every message from ODMain as ODMain validates the provider's: any code in ATAK's process can send them.
- Put no secrets in extras.

Phase H2 adds a display-only request report and an `inbox` extra. Neither is part of version 1.
