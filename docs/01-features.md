---
title: Features
nav_order: 2
---

# Features

## Marking

- **Two tools on the toolbar:** Friendly and Enemy. Pick an APP-6D symbol, tap the map. Enemy also marks Unknown and
  Neutral, from a slider at its top. The admin's favourite types for that identity, up to 12, and this phone's recent
  marks come first.
- **Thumb bar:** buttons fixed to the map's bottom-left corner, within a thumb's reach, flush on ATAK's bottom bar and
  only as wide as they are, upright or on its side, in two rows: the Inbox alone above; below, up to 2 family plugin
  buttons, ordered by provider id, each with the plugin's own icon and label, then the Markers group, Enemy and
  Friendly, with "Markers" centred over the two and a thin grey bracket down to them. Where the group starts the row,
  the Inbox sits just above the caption. Each is an icon over its name, and no name gets smaller to fit. The bar never
  covers ATAK's bottom readout. Upright it stays flush in its corner, in two rows, whatever ATAK shows around it, an
  open pane included. On a phone on its side, where the map is short, it never covers an ATAK pane's handle, ATAK's
  "Network Signal Derived" line or its zoom buttons: where it would reach them it has one row, the Inbox at its left
  end, just above whatever is in the way. It hides while a sheet, draw mode, the pen or the firing-area editor is up.
- **Popups:** no title while placing. Upright, the first slider sits beside ✕ at the top: Neutral, Unknown and Enemy
  in the Enemy popup, the marker kinds in Friendly. Edit keeps its header.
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
- **Landscape:** the Friendly and Enemy popups keep every control at full size, in two columns, with Cancel,
  MGRS and Place in their header.

## Sharing

- **Send to…** on the radial menu and on the after-place card, with every destination in one list:
  - a Data Sync feed;
  - your favourite destination;
  - an ATAK role, such as HQ or Medic;
  - a family plugin, such as To Element through ODMatrix.
- **HAND TO cards** on a mark, for family plugins that act on marks of that identity, such as fires on enemy marks.
- **Standard CoT:** every item is standard CoT with an APP-6D code, so any TAK client draws it. New items carry ATAK's
  own author stamp, set the way ATAK's own tools set it.

## Reading

- **Inbox** on the toolbar and the thumb bar, with a badge, showing:
  - arrivals banded by distance, close and near;
  - Reported by your unit: a leader's fresh enemy reports by who first reported them, however they reached the phone,
    the leader's own included: one count per sub-unit, one for the leader's unit itself, as its HQ (1K HQ), and one
    for others. Each count opens its reports, each naming the person who reported it and their unit;
  - a New strip;
  - Received and All received, by original author, CASEVAC requests included;
  - For you;
  - a card for each item.
- **Enemy near me:** what the Inbox counts as near, 1 km, 10 km or a value of your own from 1 to 50 km, set per phone
  in the admin pane. It is 1 km until set.
- **Alerts:** a banner for new arrivals, with No buzz to silence them for a while. The badge marks a close enemy.
  The banner sits under ATAK's toolbar and never covers ATAK's compass, lock and zoom buttons: it starts right of
  them, or, where that leaves it too narrow, sits below them. Where below them it would cover the thumb bar, as on
  its side with a wide ATAK pane open, it stays beside them, narrower.
- **Timelines:**
  - a feed's history, read from TAK Server, read only;
  - a Direct timeline of what reached you directly, kept for 24 hours across restarts;
  - Data Sync's own timeline, opened from a feed or a feed item, where Data Sync is loaded. Built, not yet checked on
    a device.

## Setup and admin

- **Admins from Deploy App:** the admins are the users Deploy App promoted, which TAK Server knows them as. ODMain
  asks TAK Server for admins.
- **Admin setup:** an admin sets up the operation in ODMain's admin pane and publishes it from their phone to TAK
  Server. Every phone fetches it shortly after start, when the ODMain menu opens, and when Friendly or Enemy
  opens if the last fetch is more than 15 minutes old. It holds:
  - the quick-select favourites per identity;
  - the ORBAT, up to 500 units;
  - the feeds of each unit;
  - the time after which a mark is stale, 6 hours to 7 days.
- **My unit:** each user picks their own unit in ODMain. A new setup says so in a card on the map, which asks for the
  unit again when the setup no longer has it.
- **Feeds to follow:** the admin lists, per unit, the feeds its users should follow. Each phone checks its unit's
  feeds and, when one is missing, the Inbox says so and opens Data Sync, where the user subscribes. ODMain itself
  never subscribes.
- **Map wash-out:** dim the map by 25, 50 or 75 % so that marks stand out, set per phone in the admin pane.

## Planned

- **Inbox posts:** family plugins put their own rows in the Inbox. The API is specified but not built yet.
- **Unit from Deploy App:** Deploy App sets each user's unit.
- **Toolbar per role:** each role gets its own toolbar from Deploy App.
- **Drone video** on the map.

## Not in ODMain

A feature that needs its own backend is its own plugin: chat and calls are in ODMatrix, voice is in ODVoice, and
sensors will be in OpenDefence Sensors. Each can plug into ODMain through the [in-ATAK API](03-api-reference.md).
