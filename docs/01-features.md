---
title: Features
nav_order: 2
---

# Features

What ODMain does, and what is planned. The [Overview](00-overview.md#words-used-here) explains the words used here.

## Marking

- **Markers on the toolbar:** one tool for every side. A slider at its top picks Friendly, Neutral, Unknown or Enemy,
  each side's APP-6 frame over its word, and it opens on Unknown every time. Pick an APP-6D symbol, tap the map. The
  admin's favourite types for that identity, up to 12, and this phone's recent marks come first. Friendly shows the
  mark's unit and owner where a contact's activity is, and brings back the friendly mark placed last; back on a contact
  side, the contact is as it was left. Edit moves a contact only among the contact sides, and a Friendly mark not at
  all.
- **Thumb bar:** buttons fixed to the map's bottom-left corner, within a thumb's reach, flush on ATAK's bottom bar and
  only as wide as they are, in two rows: the Inbox alone above; below, up to 2 family plugin buttons, ordered by
  provider id, each with the plugin's own icon and label, then Markers. Each is an icon over its name, and no name gets
  smaller to fit. The bar never covers ATAK's bottom readout: where two rows cannot sit beside it, as upright with
  Finnish labels and two family plugin buttons on the bar (such as ODMatrix's Chat and ODVoice's Voice), it has one row,
  the Inbox at its left end, beside the readout where that row fits and else just above it. Upright it stays where it is
  over an open pane's handle and ATAK's "Network Signal Derived" line. On a phone on its side, where the map is short,
  it never covers them or ATAK's zoom buttons either: it has one row while a pane is open or where the Inbox would reach
  the zoom buttons. It hides while a sheet, draw mode, the pen or the firing-area editor is up.
- **Popup:** no title while placing. The side slider sits in the header beside ✕, as tall as ✕ so each frame fits
  over its word, each word on one line, smaller where it is too long. A side change keeps the popup's top where it is,
  so the slider stays under the finger. Edit keeps its header.
- **Symbol details:** size and echelon, modifiers such as armoured or tracked, a count, HQ, task force or dummy, and
  the equipment type.
- **Marker kinds:**
  - a unit;
  - a position with its firing area;
  - a route, axis of advance, direction of attack or main supply route, with its march: the start (SP) and arrival
    (RP) thresholds, and halt and rest areas;
  - an area.
- **Lines and areas:** enemy lines and areas, and control lines.
- **After placing:** a card with Undo, Edit and Send to…. A mark you have not sent says NOT SENT in yellow.
- **Map labels:** a second line under each mark with its age, Stale, where it went (NOT SENT, Sent to a role, Local
  or Feed) and who made it.
- **Landscape:** the marker popup keeps every control at full size, in two columns, with the side slider, Cancel,
  MGRS and Place in its header.

## Sharing

- **Send to…** on the radial menu and on the after-place card, with every destination in one list:
  - a Data Sync feed;
  - your unit's usual target;
  - an ATAK role, such as HQ or Medic;
  - a family plugin, such as To Element through ODMatrix.
- **HAND TO** entries for a mark, in Send to… and on the Inbox's card, for family plugins that act on marks of that
  identity, such as fires on enemy marks.
- **Standard CoT:** every item is standard CoT with an APP-6D code, so any TAK client draws it. Items ODMain creates
  carry ATAK's own author stamp, set the way ATAK's own tools set it.

## Reading

- **Inbox** on the toolbar and the thumb bar, with a badge, showing:
  - arrivals banded by distance, close and near;
  - Reported by your unit, for a leader: the enemy reports that are not stale, counted by who first reported them,
    however they reached the phone, the leader's own included: one count per sub-unit, the first 10, one for the
    leader's unit itself, named as its HQ (`1K HQ` for company `1K`), and one for others, a later sub-unit's reports
    among them. Each count opens its reports, each naming the person who reported it and their unit;
  - a New strip;
  - Received and All received, by original author, CASEVAC requests included;
  - For you;
  - a card for each item: its symbol, its name, in two lines broken after its date-time group where it is long, with the
    distance at the end of its line, what became of it, and who added it on a small line of its own; an item with no
    symbol shows a plain glyph instead, a line, an area's outline or a point's ringed dot, in its map colour where it is
    a line or an area on your map. On its side, where the map is short, a family plugin's action sits in the chips' row,
    who added it joins the caption's end, then the caption gives up whole lines, all of them where a long name needs
    the room: the name always shows whole, its date-time group and all, no line is cut through, and who added it always
    shows. Opening a card flies the map to the item once the card is in place, a family plugin's action and all, and
    zooms so it, or its whole shape, fills a sensible part of the map clear of the card, above it upright and beside it
    on its side, a marker, the item's point or you, kept a marker's margin inside where it would come nearer the edge.
    An alert's banner keeps you in view too where you are within 5 km of the item. An item not on your map flies to
    where its feed's history last put it, and a ring in its identity's colour, with its symbol in it, pulses there for a
    few seconds so the eye finds it, never your own blue; it is drawn over the map only, nothing is placed, saved or
    sent.
- **Enemy near me:** what the Inbox counts as near, 1 km, 10 km or a value of your own from 1 to 50 km, set per phone
  in the admin pane. It is 1 km until set.
- **Alerts:** a banner for new arrivals, with No buzz to silence them for a while. The badge marks a close enemy.
  A close enemy also buzzes, long-short-long, even through Do Not Disturb, which keeps every other buzz still. A phone
  set to silent stays still, and so does one whose Do Not Disturb lets only alarms or nothing through: Android sets
  its ringer to silent for those.
  The banner sits under ATAK's toolbar and never covers ATAK's compass, lock and zoom buttons: it starts right of
  them, or, where that leaves it too narrow, sits below them. Where below them it would cover the thumb bar, as on
  its side with a wide ATAK pane open, it stays beside them, narrower.
- **Timeline history:** how far back Timelines reach and read, 24 hours, 3 days or 7 days, set per phone in the admin
  pane. It is 7 days until set.
- **Timelines:** one left-to-right time axis as far back as Timeline history reaches, opened at now on the last 24 hours
  and fitted from their oldest change, with − and + or a pinch to zoom out to all of it; days before yesterday named by
  weekday, and every day change named, today at the axis's end where its midnight's time has no room or the axis shows
  days alone; a day with no room for its name, or one that would come within an em of the axis's end, is named by its
  weekday, then by its date (Fri, then 23). A lane for each of your feeds and Direct, the busiest first, each folded to
  one line until you unfold it: its name, how many changes are in view, a change of 3 times as 3, and a strip of ticks
  where they are; the phone remembers each lane's fold, and an ⓘ at the line's end opens the lane's info. A folded
  lane's strip is hatched before what has been loaded of it, or before a read's cap left older changes out, and with no
  change in view there its line says so after its status: Not loaded yet (Offline · Not loaded yet), Older not shown, or
  for Direct when it began, Nothing seen before Tue 13:07. A lane kept unfolded always keeps its fold arrow. Unfolded,
  each change is one pill at its time, its symbol (its plain glyph where it has none) and short name, the name before
  the symbol where there is room only there, and under the name, very small, who added it (By ALFA-2, By you; in
  Finnish, Merk. ALFA-2, Oma merkintä), for a line, an area or a route known only from its feed's history who first
  added it, you where this phone first added it; a small dot on a new item's symbol, a − on a removed one's, up to 2
  rows a lane upright and 3 on its side. Older marks that crowd give up their names first, and only changes whose
  symbols would touch merge into a count mark: its newest item that was not removed, its name where it fits, and always
  +4. It lists them, each with who added it on a small line of its own. Lanes keep their height as they scroll and zoom.
  A tap on a change, or on a row of a count mark's list, opens its details over Timelines: who added it, when it was
  observed, its MGRS and how far and which way it is from you, its status, and a small picture of where it is from you,
  north up, a square beside the facts upright, its rings' distances clear of the north mark, your dot and the item: a
  point as its symbol, a line or an area as itself, in its map colour, or by its plain glyph where only its place is
  known, left out where it would measure nothing, without a position fix. ODMain draws it itself: ATAK's only picture of
  an area, its imagery capture, reads imagery files on a background thread and shows no marks. Close and go to closes
  Timelines, flies the map to the item and opens its card. It takes the Inbox's place while open and keeps still: a
  change that arrives shows Update, which brings it up to now:
  - a feed's history, read from TAK Server, read only. The reads in the background, at every start and every 2
    minutes, ask for the last day at most, and an hour after an answer too large to read. A lane reads further back,
    as far as Timeline history reaches, only as you unfold it or scroll or zoom back past what was read, once each time
    Timelines open, one read at a time, and those not yet sent are dropped as Timelines close; an answer too large, or
    two failed reads in a row, makes its next such read ask for 3 days, then none. A folded lane shows only what was
    read, and a lane says while it reads and where older changes are not shown; a feed's lane with no change in what
    was read still unfolds, to read further back, while Timeline history reaches past it. Older changes join the lanes
    where they stand, in the Timelines open as they come in, once no finger is on the lanes and they are still; a
    newer one that comes with them still waits for Update. The Inbox lists the last day;
  - a Direct timeline of what reached you directly, kept for 7 days across restarts and shown as far back as Timeline
    history reaches;
  - Data Sync's own timeline, opened from a feed or a feed item, where Data Sync is loaded.

## Setup and admin

- **Admins from Deploy App:** the admins are the users Deploy App promoted to admin. ODMain asks TAK Server, which
  knows them as admins.
- **Admin setup:** an admin sets up the operation in ODMain's admin pane and publishes it from their phone to TAK
  Server. Every phone fetches it shortly after start, when the ODMain menu opens, and when Markers
  opens if the last fetch is more than 15 minutes old. It holds:
  - the quick-select favourites per identity;
  - the ORBAT, up to 500 units;
  - each unit's usual targets, the first its one-tap target in Send to… and the next its alternative;
  - the feeds of each unit;
  - the time after which a mark is stale: the admin picks 6 or 12 hours, 1, 2 or 7 days, and a setup from a template
    may hold any value from an hour to 30 days.
- **My unit:** each user picks their own unit in ODMain. When the phone takes a new setup, a card on the map says so
  and names the user's unit in it, or who published it when someone else did before; when the new setup does not hold
  the user's unit, the card asks them to pick it again.
- **Feeds to follow:** the admin lists, per unit, the feeds its users should follow. Each phone checks its unit's
  feeds and, when one is missing, the Inbox says so and opens Data Sync, where the user subscribes. ODMain itself
  never subscribes.
- **Map wash-out:** dim the map by 25, 50 or 75 % so that marks stand out, set per phone in the admin pane.

## Planned

- **Inbox posts:** family plugins put their own rows in the Inbox, and urgent ones alert as Requests for me. The API
  is specified; the receiver is not built yet, so the Alerts sheet offers no Requests for me.
- **Unit from Deploy App:** Deploy App sets each user's unit.
- **Toolbar per role:** each role gets its own toolbar from Deploy App.
- **Drone video** on the map.

## Known limitations

- Opening Data Sync's own timeline from a feed or a feed item has not been tested on a device.

## Not in ODMain

A feature that needs its own backend is its own plugin: chat and calls are in ODMatrix, voice is in ODVoice, and
sensors will be in OpenDefence Sensors. Each can plug into ODMain through the [in-ATAK API](03-api-reference.md).
