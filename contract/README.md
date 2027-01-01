# ODMain wire contract

What ODMain (OpenDefence Main, the ATAK plugin in this repo) sends and accepts over TAK, for anyone building against it
in any language: drone adapters, sensor gateways, a server-side TAK client that files items into feeds. Version 1.
`:core`'s tests are the executable fixtures (`core/src/test/kotlin/…/item/OdmainDetailTest.kt`,
`…/item/RequestTest.kt`, `…/symbol/MilSymbolTest.kt`). The in-ATAK API for family plugins (the other OpenDefence ATAK
plugins) is in `IN-ATAK.md`, and the setup an admin publishes, with its ORBAT (order of battle: the operation's units),
in `setup.md`. CoT (Cursor on Target), Data Sync feed and the other terms used here are defined in
[the overview](../docs/00-overview.md#words-used-here).

## Rule one: standard CoT first

Every item is an ordinary CoT event that plain ATAK, WinTAK and iTAK draw correctly:

- the CoT `type` is the MIL-STD-2525C-derived type ATAK itself maps the symbol to, e.g. `a-h-G-U-C-I`;
- points carry the APP-6D (MIL-STD-2525D) code in `<__milicon id='…'/>`, all but a cover point (below); lines and
  areas in `<__milsym id='…'/>`, with `<unitmodifier code='T'>…</unitmodifier>` children for names and designations;
- a point's `<point>` carries `hae`, metres above the WGS 84 ellipsoid, where ATAK's terrain or the family plugin that
  asked for the mark (`IN-ATAK.md`, `P.MARK_OPEN`) gave its height, and `ce`, the radius in metres of the circle that
  holds the true spot 9 times in 10, only where the point has one: from such a plugin, or set in ATAK's own details.
  One that is not known is `9999999.0`, as ATAK writes it;
- ODMain's own fields go in one `<__odmain …/>` detail. A client that does not know it loses nothing it could draw;
- the name is the user's, or the type's, with no stamp; `<remarks>` starts with the placing date-time group (DTG)
  `DDHHMMZMONYYYY`: the phone's local time, its zone letter and a 4-digit year, e.g. `181423COCT2026`, on a line of its
  own, then the user's description, if any, on the next line (`…/item/RemarksTest.kt`). The letter is the phone's offset
  from UTC at that moment: `Z` is 0, `A` to `I` are +1 to +9, `K` to `M` are +10 to +12 and `N` to `Y` are -1 to -12
  (`B` in Finland in winter, `C` in summer). An offset with no letter (not whole hours, or past 12) gives the time in
  UTC and `Z`. A receiver also reads the older `DDHHMMMONYY` (`181423OCT26`), which marks placed by earlier releases
  keep, and another client's DTG with a zone letter (`291530ZOCT26`). A title that starts with any of these and `-` is
  read as that stamp and the name after it. Releases before 1.6 read the new DTG line as the first line of the
  description;
- a new item carries ATAK's own author, set once when ODMain creates it and never by an edit, as ATAK's own tools do.
  A point gets `<link relation='p-p'/>` with `uid` this device's uid, `type` its device type (ATAK's `deviceType`),
  `parent_callsign` and `production_time`, which ATAK sends on as `<link>` and `<creator>`; a line, an area or a route
  gets `<creator uid type callsign time/>`. A uid that already has an author keeps it, and Data Sync rewrites a
  point's author to its last publisher. Receivers take the author as the sender's word, a hint and never proof.

## Land unit codes

`100` (or `110`, see below) + identity + `1000` + echelon + entity + sector 1 + sector 2 (`0000` for none, see
below), 20 digits:

| Part     | Values                                                                                                                                                                                              |
| -------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| identity | `1` unknown, `3` friend, `4` neutral, `6` hostile                                                                                                                                                   |
| echelon  | `00` none, `11` team, `12` squad, `13` section, `14` platoon, `15` company, `16` battalion, `17` regiment, `18` brigade                                                                             |
| entity   | e.g. `000000` unspecified, `121100` infantry, `121102` mechanised infantry, `120500` armour, `120400` anti-armour, `130300` field artillery, `130800` mortar, `121300` reconnaissance, `121900` UAS |

The first two digits are the version of the symbol table: `10` APP-6D, `11` 2525D. The layout after them is the
same, and a reader accepts both. ATAK 5.6.0.24 and later draw a code only in the version of their own table, so
ODMain's builds for every ATAK line hand ATAK `11`, and on TAK a mark's code carries it. Everything else ODMain keeps or
passes on (files, setups, hand-offs, Inbox posts and the in-ATAK API) carries `10`, and ODMain reads `110` as `100`.

Finnish units follow SML, the Finnish military symbol reference: a ryhmä (squad, two dots) is `13`, and a partio
(patrol, one dot) is `12`.

## What a point carries besides its type

ODMain reads and writes only these, and refuses a code with anything else (`MilSymbolTest`):

| Set                 | Size, digits 9–10 | Digit 8               | Sector 1, digits 17–18                                  | Sector 2, digits 19–20                              |
| ------------------- | ----------------- | --------------------- | ------------------------------------------------------- | --------------------------------------------------- |
| `10` land unit      | echelon           | HQ, task force, dummy | `14` riot control, `20` dog, `58` armoured, `61` sniper | `01` airborne, `42` ski, `51` wheeled, `77` tracked |
| `11` land civilian  | echelon           | none                  | `09` refugees, `14` aid organisation                    | `01` leader                                         |
| `15` land equipment | `00`              | dummy                 | `16` armoured                                           | `05` tracked, `08` wheeled                          |
| `01` air            | `00`              | dummy                 | `01` attack, `18` reconnaissance                        | none                                                |
| `25` control point  | `00`              | none                  | none                                                    | none                                                |

Digit 7 is the status, on every set: `0` present, `1` anticipated, drawn with a dashed frame, and `4` destroyed. Set
`25` carries only the control points ODMain's Markers tool offers, under CoT type `b-m-p-s-m`: `131400` gathering
point, `160100` observation post, `160204` listening post, `160202` forward observer, `250100` firing position,
`160300` cover point, `130300` checkpoint, `131100` meeting point, `160205` guard post, and `131600` and `131500`, the
start and arrival thresholds of a march (`…/symbol/GraphicTest.kt`). ODMain sends each with its code except a cover
point, which is for the unit's own use: that goes as ATAK's own purple spot under the same CoT type,
`<color argb='…'/>` and `<usericon iconsetpath='COT_MAPPING_SPOTMAP/b-m-p-s-m/…'/>`, with no `<__milicon>`.

Text fields go in `<unitmodifier code='…'>` children of `<__milicon>`: the equipment type in `H` on sets `10` and
`11`, where ATAK draws no `V`, and in `V` on the others; a count, `1`–`999`, in `C` on set `15`. Air has no `C`, so
an air mark's count is only in `__odmain n` and before its name, `3× FPV`. An update sends every field empty that the
mark no longer uses.

## `<__odmain>`, kind `obs` (observation, and any mark ODMain places)

| Attribute | Required | Value                                                                                                                                      |
| --------- | -------- | ------------------------------------------------------------------------------------------------------------------------------------------ |
| `v`       | yes      | `1`                                                                                                                                        |
| `k`       | yes      | `obs`                                                                                                                                      |
| `n`       | no       | count, `1`–`999`, ASCII digits only                                                                                                        |
| `a`       | no       | activity: `mov`, `sta`, `dig`, `fir`                                                                                                       |
| `h`       | no       | heading of movement, degrees true, `0`–`359`                                                                                               |
| `o`       | no       | owner: the callsign of who drew and keeps the mark, 1–24 characters of the Basic Multilingual Plane, no `\|`, control or format characters |
| `u`       | no       | unit: ORBAT id the mark belongs to, `[A-Za-z0-9._-]{1,32}`; on a report, the unit that reported it                                         |
| `r`       | no       | roles: the ATAK roles this copy was sent to, comma-separated, each once (see below)                                                        |
| `t`       | no       | placed: when the mark was placed, epoch seconds, ASCII digits (see below)                                                                  |

Receivers ignore unknown attributes and reject the whole detail if a known one is malformed, if there are more than
16 attributes, or if any value is longer than 64 characters. ODMain hands `o` on (`IN-ATAK.md`) only when it is a text
by that contract's rule.

`u` on a hostile, unknown or neutral mark is the unit that reported it, the report's origin: the marker popup has no
Unit cell for these, and ODMain sets it to this device's own unit (My unit, the ORBAT unit the user picked) as set at
placing, none while none is set. It is set once: an edit never changes it, Edit a copy (the marker popup's action that
places a new mark from the one edited) places a new report in this device's unit, and every copy ODMain makes carries
it on, someone else's mark too, to a role, to a feed or again after an edit, so a relay, a republish or a later change
never makes it the relayer's.

A leader, a user whose unit has sub-units, sees the reports counted by `u` at the top of the Inbox, rolled up to the
leader's sub-units; one from outside the leader's unit, with a unit the leader's ORBAT does not know, without `u`, or
from the leader's eleventh or a later sub-unit counts under Others. It is the sender's word, as `o` is: it steers those
counts and the Inbox's "seen by" line, which names who reported a report and their unit, never trust.

An ORBAT id names a unit within one setup (`setup.md`), and setups do not share them. A unit's designation path is its
designation with those of the units above it, e.g. `1R/1J`.

- A unit the admin adds in the admin pane, from a template or alone, gets a random id: `u` and eight of `0-9a-z`.
- Start over and Import, which replace the admin's ORBAT with a built-in template or with a template file, keep the id
  of a unit whose designation path is the same in the list they replace, and give every other a random one.
- A TAK server holds one operation: a publish keeps each id that the setup the phone took from that server, or the
  newest there, has, and gives every other unit, such as one with a built-in id or one from another server's setup,
  the id of the newest one's unit with the same designation path, else a random one. An admin's draft takes the ids
  of the setup in use by designation path in the same way.
- The built-in ids, such as `k-j1`, are those of the built-in ORBAT (`setup.md`, What a phone does). Only phones
  without a setup use them, so their reports count under Others once a setup with ids of its own is in use. Built-in
  ids that a server's setup already holds stay through every publish, as marks carry them: two setups that hold them
  can share ids, and a report from the other's unit then counts as this setup's unit of that id.

On a friend's mark `u` is the unit the mark belongs to, picked in the marker popup's Unit cell. An edit in ODMain keeps
a mark on its side, so `u` keeps its meaning: a hostile, unknown or neutral mark can change only among those three,
and a friend's mark stays a friend's.

`r` (unrelated to `req`'s `r`, its topic) is set only on the copy ODMain sends straight to the phones holding an ATAK
role, and names every role the mark went to, of `HQ`, `Team Lead`, `Forward Observer`, `RTO`, `Sniper`, `Medic` and
`K9`, exactly so spelt and with no spaces around the commas. It is not part of the mark: a feed copy never has it, and a
receiver keeps it for that copy's map label alone (`Local, sent to HQ by KILO-4`), trusts it for nothing else and
never sends it on. It is one of two exceptions to the malformed-value rule above (the limits still hold): a malformed
`r` is dropped alone and audited, and the rest of the detail is kept, so a role a later ATAK adds never costs a receiver
built for an older one the mark. Fixtures
(`…/item/OdmainDetailTest.kt`): `HQ`, `HQ,Medic` and `HQ,Team Lead,Forward Observer,RTO,Sniper,Medic,K9` are accepted;
an empty value, `hq`, `HQ,`, `,HQ`, `HQ,HQ`, ` HQ`, `HQ, Medic`, `HQ;Medic`, `Team Member` and `Commander` are
dropped.

`t` is when the mark was placed, the moment its popup opened, when its DTG is taken: ODMain sets it on every mark it
places, an edit never changes it, and every copy ODMain makes carries it on, someone else's mark too, to a role, to a
feed or again after an edit. A receiver counts the mark's age from it, never later than the copy's CoT `time`, so its
map label, its Stale, the Inbox, its card and the hand-off `time` (`IN-ATAK.md`) tell how old the observation is, not
when this copy was sent. It is the sender's word, as CoT `start` is, and grants nothing else. It is valid as ASCII
digits within 30 days before the copy's CoT `time` to 60 s after it; within the limits above, anything else is dropped
alone and audited, without content, and the mark's age counts from its CoT `start`, else its `time`, as without `t`. A
sender never lets `t` fall out of that window: once the mark is older, its copies carry 30 days less a minute before
their CoT `time`, which stays valid through a relay that stamps a later CoT `time`, as TAK Server does, and reads stale
under any stale hours (under 720 h, the most a setup may set, a minute after the send). `t` is optional and leaves `v`
at `1`: a receiver that does not know it ignores it. Fixtures for a CoT `time` of 2026-10-20T10:00:00Z: `1792490400`,
`1789898400` (30 days before), `1792490460` (60 s after) and `01792490400` are accepted; an empty value,
`1789898399`, `1792490461`, `1792490400000` (milliseconds), `-1792490400`, `+1792490400`, ` 1792490400`,
`1792490400.0`, `1.79249e9`, `0x6AD73BA0`, non-ASCII digits and an ISO date are dropped. A mark placed at
`1789812000` (31 days before) is sent as `1789898460`.

A copy ODMain sends to a role carries a CoT `stale` counted, as placing counts it, from its observation time (`t`, else
when its copy was sent): plus the sender's stale hours at the send for a hostile, unknown or neutral mark, else a year
(`…/relevance/RelevanceTest.kt`). TAK Server relays it even when that is past. A feed copy is made by Data Sync, which
gives it ATAK's default `stale`, a year after Data Sync sends it. ATAK expires neither: every ODMain mark carries
`<archive/>`, and ATAK keeps an archived mark on its map past its `stale`. Receivers count Stale themselves, from `t`
and their own stale hours.

## `<__odmain>`, kind `req` (request) and `ans` (answer)

A request asks for something to be done about a mark; whoever does it answers. Both are implemented for the topic
`fires`: Request fires and The answer (below). A device applies an answer only to a request it sent, and only as a legal
next state: `snt` → `rcv` → `acc` or `rej`, `acc` → `don` (`rcv` may be skipped); a later answer in the same state `rcv`
or `acc` updates its line, as when the request is given to another team (`Assigned 1J`). `acc` → `rcv` opens the request
again, as after an abort or a cancel (`Aborted, open again`). It still lapses 120 minutes after its asking. After an
`acc`, an `rcv` counts only if newer than the latest answer. While it is the latest, only newer answers count; after a
new `acc`, answers made no later than the old `acc` are still dropped. A reopening `rcv` that arrives before the `acc`
it follows is not seen as one: that `acc`, arriving late, is applied. An older
ODMain drops a second `rcv`, and `rcv` after `acc`: the answering device refuses it as not a legal next state, and the
asker's device keeps the line it had.

`req` and `ans` carry ODMain's own topics only. They are unsigned: a request proves nothing about who asked, and an
answer nothing about who answered. A family plugin's topics travel in that plugin's own CoT detail, never in
`<__odmain>`.

| Attribute | Kind  | Value                                                                                                                                                       |
| --------- | ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `v`, `k`  | both  | `1`, and `req` or `ans`                                                                                                                                     |
| `id`      | both  | request id, `[A-Za-z0-9._-]{1,32}`                                                                                                                          |
| `r`       | `req` | topic, what is asked: `[a-z][a-z0-9-]{0,15}`; `fires` is the one ODMain sends                                                                               |
| `t`       | `req` | uid of the mark or the drawn area it is about, the CoT uid grammar `[A-Za-z0-9._:-]{1,64}`                                                                  |
| `g`       | `req` | `area` when `t` is a drawn area; absent for a mark                                                                                                          |
| `to`      | `req` | the fires plugin asked: its `provider` (`IN-ATAK.md`, Grammars)                                                                                             |
| `x`       | `req` | the values chosen in that plugin's sheet, comma-separated, each `[a-z0-9-]{1,16}`, at most 3; absent when it showed none. ODMain reads no meaning into them |
| `ts`      | `req` | when it was asked, epoch seconds, ASCII digits, under the window rule of an `obs`'s `t`                                                                     |
| `u`       | `req` | the asker's unit, its ORBAT id `[A-Za-z0-9._-]{1,32}`: the asker's My unit, absent when unset                                                               |
| `s`       | `ans` | new state: `rcv`, `acc`, `rej`, `don` (never `snt`)                                                                                                         |
| `l`       | `ans` | the answering plugin's line, a text of 1 to 48 characters (`IN-ATAK.md`, Fires)                                                                             |
| `by`      | `ans` | the answering plugin's label, a text of 1 to 24 characters                                                                                                  |

### Request fires

- **Asking.** The target button on ATAK's radial menu of a mark or a drawn area that a fires plugin takes opens the
  Request sheet: the switch between the fires plugins, and under it what the chosen plugin offers (`IN-ATAK.md`,
  Fires, Asking). ODMain offers no request of its own: with no fires plugin there is no button. Send makes the request
  for that plugin, with the values chosen, and sends it to the fires feed, `FIRES`, through Data Sync as a mark is
  sent to a feed. The name matches exactly first, else ignoring case, so `fires`, as Data Sync's Create dialog spells
  it, is found too; two feeds that differ only by case count as two, and Send is off. Without that feed among Data
  Sync's writable feeds the sheet says so, Send is off, and nothing is made.
- **No server.** A request made while no TAK server is connected waits on the asker's map and goes to the fires feed
  once one has been connected for 15 seconds, as a held answer does; with two servers connected, it waits for the one
  that holds the feed. The 15 seconds count from when no server at all was last connected, so the feed's server coming
  back while another stays up gets no wait. It stays held over an ATAK restart. The Request sheet says so under Send
  while none is connected. While it waits, the asker's Sent row says Waiting to send, dated with the time it was asked,
  and Cancel request on its card takes it back unsent. One that waits past its 120 minutes is never sent: its row says
  Not sent from that minute, connected or not, and its card no longer offers Cancel request. One whose feed Data Sync
  then does not list as writable is never sent either, and its row says Not sent. A fires plugin on the asking device
  is handed it only once it went.
- **Over a restart.** The asker's Sent rows stay over an ATAK restart for a day after the asking, each with its latest
  answer and whether its carrier left the feed, and come back read. After a restart, a request this device sent is
  still `mine` to a fires plugin that asks again. They are kept in the private file of held sends, which ODMain reads
  back strictly: a line it cannot read is dropped and counted for the AUDIT log.
- **What is asked about goes along.** When the mark or area is one ODMain placed on this device, ODMain sends it to
  the fires feed with the request, so every phone on the feed has it; someone else's item is never re-sent.
- **The carrier is an event of its own,** never the mark: one item holds one `<__odmain>`, and a request must not
  re-send someone else's mark. Its uid is `odmain-req-<id>`, with a new token as `id`; its type `b-m-p-s-m`, at the
  mark's point as the asker saw it, or at the centre of the area; `how` `h-e`; `time` and `start` when asked; `stale` 120 minutes later, when an
  untaken request lapses; `<archive/>`; the author link as ATAK sets it; its name the plugin's label, `: ` and the mark's or area's
  name; its remarks the labels of the options chosen. Its detail is `<__odmain v="1" k="req" id r="fires" t g to x ts u/>`,
  `g` only for an area, `x` only when the plugin showed choices and `u` only when the asker's My unit is set.
  On a phone with ODMain the point draws no label and takes no tap; a phone without ODMain shows it as a named point,
  next to the mark, until it lapses. ODMain hides the point on its own map then, counted from the request's `ts`, else from the copy's CoT time, and keeps the item.
- **Receiving.** ODMain's detail handler stores a well-formed `req` on its own item, under `odmain.req.` keys
  (`odmain.req.k`, `odmain.req.id`, `odmain.req.r`, `odmain.req.t`, `odmain.req.g`, `odmain.req.to`,
  `odmain.req.x`, `odmain.req.ts`, `odmain.req.u`), never under the `obs` keys, with its note of the copy's CoT time (`odmain.local.sent`) as on every
  item it reads. A family plugin reads a request from there, never from the XML. A malformed `req` is dropped whole and
  counted for the AUDIT log, without content. The request's point is not a mark: it gets no Inbox row, alert or label
  line of ODMain's.
- **Taking.** The plugin a request names takes it through ODMain's in-ATAK Fires API (`IN-ATAK.md`, Fires) and tells
  ODMain how it is going in its own words; ODMain answers on the feed (below). No other plugin is handed it.

### The answer

- **The carrier is an event of its own,** made by ODMain on the answering device from the plugin's FIRES_STATUS. Its uid
  is `odmain-ans-<id>-<8 hex>`, the request's id and the first 8 hex of the SHA-256 of the answering device's uid, so
  two answering devices never overwrite each other and one device's answers replace its own. Type `b-m-p-s-m`, at the
  request's point; `how` `h-e`; `time` and `start` now; `stale` 24 hours later; `<archive/>`; the author link as ATAK
  sets it; its name the plugin's label, `: `, the item's name and the plugin's line, cut to 64 characters: the item's
  name first, to 8, then the end of the line; its remarks the line. Its detail is `<__odmain v="1" k="ans" id s l by/>`.
  Sent to the fires feed, `FIRES`, as the request was. While no TAK server is connected, the answering device keeps it
  on its map and sends it once one has been connected for 15 seconds; with two servers connected, it waits for the one
  that holds the feed. One whose feed Data Sync then does not list as writable is dropped. It stays held over an ATAK
  restart. A held answer is sent even when its 24 hours of stale time have passed, as long as the item under its uid
  still carries the answer it made: another device's answer that took the uid, or a copy with another or a malformed
  `__odmain`, is dropped. Any other copy under the uid passes, one with no `__odmain` at all too, and its CoT fields go
  out as this device's: a known limit. A newer answer to the request replaces it. ODMain hides the point on its own map
  24 hours after the copy's CoT time, and keeps the item.
- **Receiving.** ODMain's detail handler stores a well-formed `ans` on its own item under `odmain.ans.` keys, never
  under the `obs` or `req` keys, with the `local.sent` note; a malformed one is dropped whole and counted. On the
  device that asked, it is applied to the request under the rule above and shown (`IN-ATAK.md`, Fires); elsewhere it
  is only kept. Like a request's, an answer's point gets no Inbox row, alert or label line of ODMain's, draws no label
  and takes no tap.

### Carriers by uid

ODMain knows these items by their uid as well as by their detail: my feeds' history names items by uid alone, and a
phone may not read another plugin's detail. It shows none of them as a mark: no Inbox row, alert, label line or
Timelines entry.

| uid starts with | Item                                |
| --------------- | ----------------------------------- |
| `odmain-req-`   | a request's carrier (Request fires) |
| `odmain-ans-`   | an answer's carrier (The answer)    |
| `uavops.quo.`   | UAVOps's quota card                 |
| `uavops.asg.`   | UAVOps's assignment card            |
| `uavops.dec.`   | UAVOps's decline card               |

A family plugin that adds an item kind to hide gives it a prefix of its own, added here; ODMain's marks never take
one. The uid is the sender's word, as the detail is.

## TAK feed change notices (`t-x-m-c`), read only

ODMain reads TAK Server's feed change notice in ATAK's process, only from a configured server, as a hint: it labels
Inbox rows with their feed, confirms this device's own feed sends, names who changed or removed my marks, and makes a
feed on the open feed list (TAK Server's list of public feeds without a password,
`/Marti/api/missions?passwordProtected=false&defaultRole=true&tool=public`) one of this device's feeds for a day, its
history read sooner than the regular interval, so the feed's own items may then alert as those of its other feeds do. It
never alerts by itself: only an item arriving on the map, or a mark of mine leaving it, can alert, and the notice
decides whether that offers a silent banner (new in a feed, or my mark changed or removed by another device). A forged
notice can at most turn such an arrival or removal into a banner, or show my own send as confirmed. It never grants
trust or editing, and never creates, moves or deletes anything. It is read with an allow-list:
`<mission type='CHANGE' tool='public'>` with a name of 1 to 64 characters and nothing hidden, holding one
`<MissionChanges>` of 1 to 50 `ADD_CONTENT` or `REMOVE_CONTENT` changes of map item uids or of files. A file's change
(`<contentResource>`, no `<contentUid>`) is skipped and never read: no file name, hash or submitter. The notice keeps
its map item changes. `contract/feed-change/` holds the notices a receiver must accept and those it must drop whole
(`core/src/test/kotlin/…/send/FeedChangeTest.kt`).

## Data Sync's timeline (`SHOW_TIMELINE`), sent only

Where Data Sync is loaded, a feed's timeline and a feed item's card offer Data Sync's own full timeline. ODMain sends
`com.atakmap.android.datasync.timeline.SHOW_TIMELINE` on `AtakBroadcast`, in ATAK's process, with `mission`, the feed
contact uid Data Sync itself lists for a writable feed, or `*` for every feed, and either `item`, a uid of the CoT uid
grammar, or `scrollTop` true. It never sends `showAvailableUIDs`, which starts downloads, and never takes `mission` from
a notice (`core/src/test/kotlin/…/send/FeedTest.kt`). Data Sync documents the action, not these extras: if they
change, its timeline opens unscrolled.
