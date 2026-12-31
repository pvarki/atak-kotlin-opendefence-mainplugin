# ODMain Inbox posts, version 1

How a family plugin (another OpenDefence ATAK plugin) in the same ATAK puts a row in ODMain's Inbox: a request that
needs the user, information, or the state of a request the user sent. The posts are on: ODMain's compiled table of
sources holds UAVOps (`fi.opendefence.atak.uavops`, labelled Drones, Lennokit in Finnish), ODMain sends READY at start
and OPEN on a tap. Version 1. `:core`'s tests are the executable fixtures
(`core/src/test/kotlin/…/inbox/InboxPostFixturesTest.kt` over `contract/inbox/accept.txt` and `reject.txt`, and
`…/inbox/InboxPostsTest.kt`). ODMain (OpenDefence Main) is the ATAK plugin in this repo; provider, AtakBroadcast and the
other terms used here are defined in [the overview](../../docs/00-overview.md#words-used-here).

ODMain shows a provider's row and hands control back on a tap. Everything else is the provider's: its sheet, its
words, its states, its wire format and its audience. ODMain holds none of a provider's vocabulary, stores no post and
sends nothing over TAK for one.

## Transport

The rules of `IN-ATAK.md` hold: `AtakBroadcast` inside ATAK's process only, never an Android system broadcast;
actions start with `fi.opendefence.atak.main.api.`, written `P.` below; String extras only, at most 64 characters,
without control or format (bidi) characters; a receiver reads only the extras listed, with `getStringExtra`. A post
with a listed extra missing or malformed is dropped whole and counted in ODMain's AUDIT log, never half-applied.

The actions are `fi.opendefence.atak.main.api.INBOX_READY`, `fi.opendefence.atak.main.api.INBOX_POST`,
`fi.opendefence.atak.main.api.INBOX_CLEAR` and `fi.opendefence.atak.main.api.INBOX_OPEN`.

## `P.INBOX_READY`, ODMain to all

`v`, the version ODMain speaks. Sent when ODMain starts: a provider PINGs, then posts again whatever is still open, with
the `nonce` of the reply, since ODMain keeps no post across a restart. Any app can forge a READY (`IN-ATAK.md`, Trust),
so a provider takes it only as a cue, as it takes a DISCOVER.

## `P.INBOX_POST`, provider to ODMain

| Extra    | Required   | Value                                                                                  |
| -------- | ---------- | -------------------------------------------------------------------------------------- |
| `v`      | yes        | `1`                                                                                    |
| `source` | yes        | the provider grammar of `IN-ATAK.md`, and a source in ODMain's compiled table          |
| `id`     | yes        | `[A-Za-z0-9._-]{1,32}`, the source's own id for the row                                |
| `kind`   | yes        | `needs` (needs the user), `info` (for information) or `sent` (a request the user sent) |
| `state`  | for `sent` | `snt` sent, `rcv` received, `acc` accepted, `rej` rejected or `don` done               |
| `title`  | yes        | 1–32 characters of text, as below                                                      |
| `line`   | no         | the same, 1–48 characters                                                              |
| `sidc`   | no         | a 20-digit APP-6D code that ODMain draws, the row's icon; version `10` or `11` alike   |
| `target` | no         | the CoT uid grammar `[A-Za-z0-9._:-]{1,64}`: a mark to fly to                          |
| `urgent` | no         | `1` or `0`; `1` on a `needs` post interrupts, as a close enemy does                    |
| `ttl`    | no         | seconds it lives unless cleared, `1` to `999999999`; more than a day counts as a day   |
| `tone`   | no         | `urgent`, `missing`, `change` or `done`: how the row looks, as below                   |
| `nonce`  | yes        | ODMain's `nonce`, from the reply to the provider's own PING (`IN-ATAK.md`, Trust)      |

A clock time in `line` is a full date-time group, `301412BNOV2026`: a post lives up to a day and ODMain shows its line
as it came. A span within one day gives its start in full and its end as HHMM, `301410BNOV2026–1430`; a span across
midnight gives both ends in full, `282310BDEC2026–291105BDEC2026`. ODMain adds its own time after it, by the day it is
shown.

Text, in `title` and `line`: no `|`, control, format, surrogate, line or paragraph separator, private-use, unassigned
or blank-drawing character, at most 2 combining marks in a row and none first, and not blank (the text rule of
`IN-ATAK.md`, Grammars).

Tone, in `tone`, is how the source says its row looks. The four words and what each means:

- `urgent`: needs action now
- `missing`: information is missing or stale
- `change`: something changed
- `done`: the user handled it

A `v=1` source sends only these four words, and a new word needs a new `v`. ODMain draws the tone in its own fixed
palette, and a post carries no colour: a 4 dp stripe on the row's left edge, inside its rounded shape, and a faint tint
of the same colour as its fill (red, amber, blue and green in that order). A post with no `tone` looks as rows do today.
Any other value, `none` and an empty one included, makes the post malformed: it is dropped whole and counted in the
AUDIT log, without content, as a bad `kind` is. A tone is only for looks: it never changes the badge, the banner or
`urgent`. An older ODMain reads only the extras it lists and ignores `tone`, so a source may always send it.

A row is named `source:id`, so two sources never collide. A post with a key ODMain holds replaces that row in place;
a change of `kind` or `state` makes it unread once. A change of `tone` alone is in place too: the row takes the new
tone, keeps its read state and never interrupts.

## `P.INBOX_CLEAR`, provider to ODMain

`v`, `source`, `id` and `nonce` as in POST: the row leaves the Inbox and the badge.

## `P.INBOX_OPEN`, ODMain to the source

`v`, `source` and `id`. Sent only after the user taps the row: ODMain closes its own sheet first, flies to `target`
if that mark is on the map, then sends OPEN, so the source's sheet is the only one active. A source ignores an OPEN
that is not its own. A missing `target` means OPEN without a fly.

## An action on a mark

The Inbox's map card offers one family plugin's action on an enemy mark through the hand-off of `IN-ATAK.md`: the offers
that take the mark, the same chip and chooser (`IN-ATAK.md`, The chooser and its target block), the same `P.HANDOFF`.
There is no separate Inbox message for it, and ODMain never sends an action string taken from a post.

## What ODMain does

- Sources are compiled in: a source outside ODMain's table is refused and audited, and ODMain's own id is never
  accepted from a post. The source's label comes from that table, never from the post, and leads the row's title:
  `Drones: Bunker 2`.
- The title and the line are shown as the source wrote them, as plain text, never HTML.
- `needs` rows sit under the Inbox's For you heading and count on the badge until their source clears them or they
  lapse; `info` rows sit under For you and never count; `sent` rows sit under Sent, with their state in ODMain's
  generic words.
- It drops a well-formed POST or CLEAR without this start's `nonce` and counts it for the AUDIT log as forged, without
  content. It checks the `nonce` before any quota, so a forged post takes no source's room or rate. After ODMain
  restarts, a POST or CLEAR of the run before is forged.
- Quotas cap only the clutter: at most 50 rows held per source, 4 sources, and 10 posts a second from each. Over a
  quota a post is dropped.
- An urgent `needs` post goes through the same gate as a close enemy: at most one banner every 10 s, none in
  ODMain's first 20 s, and no buzz while the user has No buzz on or the phone is set to silent. Unlike a close
  enemy's, its buzz never breaks through Do Not Disturb.
- Posts are never persisted. A source's rows vanish when they lapse, or when ODMain restarts.
- Reading and opening a row, and the read state, stay on the device: nothing about them is sent.

## What a source must do

- At start, and on every READY, PING ODMain and echo the `nonce` of the reply in every POST and CLEAR; take a `nonce`
  only from the reply to its own latest PING (`IN-ATAK.md`). Post again on every READY; clear a row once it no longer
  needs the user.
- Keep `title` and `line` short and free of secrets, keys and message content: other code in ATAK's process can read
  every broadcast.
- Open its own sheet on OPEN, for its own `source` only, and treat the `id` as untrusted.
- Validate every message from ODMain as ODMain validates the source's: any app on the device can send them.

Any app on the device can put a message on the bus (`IN-ATAK.md`, Trust). The `nonce` proves only that a POST or CLEAR
comes from code in ATAK's process, never which plugin sent it: any plugin there can do everything this contract
allows. The quotas cap clutter; they are not access control.
