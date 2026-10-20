---
title: Features
nav_order: 2
---

# Features

What ODMain does today, then what is in progress and planned. Nothing is released yet.

## Marking

- **Palettes on the toolbar:** Enemy and Friendly. Pick an APP-6D symbol, tap the map. Enemy also marks Unknown and
  Neutral, from a slider at its top. The admin's favourite types for that identity, up to 12, and this phone's recent
  marks come first.
- **Symbol details:** size and echelon, modifiers such as armoured or tracked, a count, HQ, task force or dummy, and
  the equipment type.
- **Friendly kinds:**
  - a unit;
  - a position with its firing area;
  - a route, axis of advance, direction of attack or main supply route, with its march: the start (SP) and arrival
    (RP) thresholds, and halt and rest areas;
  - an area.
- **Lines and areas:** enemy lines and areas, and control lines.
- **After placing:** a card with Undo, Edit and Send to…. A mark you have not sent says NOT SENT in yellow.
- **Map labels:** a second line under each mark with its age, Stale, where it went (NOT SENT, Sent to a role, Local
  or Feed) and who made it.
- **Landscape:** the Enemy and Friendly popup keeps every control at full size, in two columns, with Cancel, MGRS and
  Place in its header.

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

- **Inbox** on the toolbar, with a badge, showing:
  - arrivals banded by distance, close and near;
  - reports grouped per sub-unit;
  - a New strip;
  - Received and All received, by original author;
  - For you;
  - a card for each item.
- **Alerts:** a banner for new arrivals, with No buzz to silence them for a while. The badge marks a close enemy.
- **Timelines:**
  - a feed's history, read from TAK Server, read only;
  - a Direct timeline of what reached you directly, kept for 24 hours across restarts;
  - Data Sync's own timeline, opened from a feed or a feed item, where Data Sync is loaded. Built, not yet checked on
    a device.

## Setup and admin

- **Admins from Deploy App:** the admins are the users Deploy App promoted, which TAK Server knows them as. ODMain
  asks TAK Server, so there is no second admin list.
- **Admin setup:** an admin sets up the operation in ODMain's admin pane and publishes it from their phone to TAK
  Server. Every phone fetches it shortly after start, when the ODMain menu opens, and when Enemy or Friendly opens if
  the last fetch is more than 15 minutes old. It holds:
  - the quick-select favourites per identity;
  - the ORBAT, up to 500 units;
  - the feeds of each unit;
  - the time after which a mark is stale, 6 hours to 7 days.
- **My unit:** each user picks their own unit in ODMain.
- **Map wash-out:** dim the map by 25, 50 or 75 % so that marks stand out, set per phone in the admin pane.

## In progress

- Inbox fixes.
- CASEVAC requests as Inbox arrivals.

## Planned

- **Inbox posts:** family plugins put their own rows in the Inbox. The API is specified but not built yet.
- **Unit from Deploy App:** Deploy App sets each user's unit.
- **Toolbar per role:** each role gets its own toolbar from Deploy App.
- **Drone video** on the map.

## Not in ODMain

A feature that needs its own backend is its own plugin: chat and calls are in ODMatrix, voice is in ODVoice, and
sensors will be in OpenDefence Sensors. Each can plug into ODMain through the [in-ATAK API](03-api-reference.md).
