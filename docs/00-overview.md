---
title: Overview
nav_order: 1
permalink: /
---

# OpenDefence Main

ODMain is an ATAK plugin that makes ATAK fast for soldiers, and the host that the other OpenDefence plugins plug
into.

## The problem

ATAK (Android Team Awareness Kit) is the Android map app that TAK users share positions and marks on. Its tools are
built for every possible user, so placing one enemy observation takes many taps through generic menus. With gloves,
under stress, that is too slow.

## What ODMain does

ODMain gives a unit's soldiers a few tools, beside ATAK's own, that do the common things in a few taps:

- **Mark:** in one Markers popup, pick the side and an APP-6D symbol, then tap the map.
- **Send:** share each mark where it belongs, to a feed, a role or another plugin, from one Send to… menu.
- **Read:** see what arrived in one Inbox, the closest first.

Every mark ODMain sends is standard CoT (Cursor on Target), and every APP-6D symbol in it carries its code. Plain
ATAK, WinTAK and iTAK users, allies included, see the right symbol without ODMain.

## How it fits together

ODMain runs inside ATAK on the phone. It talks to the other OpenDefence plugins over ATAK's in-process bus, and to
the TAK Server through ATAK.

```mermaid
flowchart LR
  subgraph atak["ATAK's process, on the phone"]
    core["ATAK<br/>map, CoT, Data Sync"]
    odmain["ODMain<br/>Markers, Send to…, Inbox"]
    bus(["AtakBroadcast<br/>ATAK's in-process bus"])
    family["Family plugins<br/>ODMatrix, ODVoice, …"]
  end
  deploy["Deploy App<br/>enrolment, admins"]
  tak["TAK Server<br/>groups, feeds,<br/>admin setup"]
  others["Other TAK clients<br/>ATAK, WinTAK, iTAK"]

  odmain <--> core
  odmain <-->|offers and hand-offs| bus
  bus <--> family
  core <-->|CoT| tak
  deploy -->|certificate| core
  tak <-->|CoT| others
```

## ODMain as a host

OpenDefence builds one plugin per backend: chat and calls are ODMatrix, voice is ODVoice. ODMain holds every feature
that needs no backend of its own. The other plugins, the **family**, can plug into ODMain instead of adding their own
buttons:

1. A family plugin **offers** an action, such as ODMatrix's "Chat…", which shares the item into a Matrix chat.
2. ODMain shows the offer where the user already is: as a row in **Send to…**, or as a **Hand to** entry for a mark, in
   Send to… and on the Inbox's card.
3. The user taps it, and ODMain **hands over** the item as the user saw it. Everything after that is the plugin's:
   its screen, its send, its backend.

A family plugin can also put a button on ODMain's thumb bar, such as ODMatrix's Chat. A tap on it only tells the
plugin.

```mermaid
sequenceDiagram
  actor User
  participant ODMain
  participant Plugin as Family plugin
  Plugin->>ODMain: PING
  ODMain-->>Plugin: version and nonce
  Plugin->>ODMain: OFFER "Chat…"
  User->>ODMain: Send to… › Chat…
  ODMain->>Plugin: HANDOFF, the item as seen
  Plugin-->>ODMain: open
  Note over Plugin: the plugin's own screen and send
  Plugin-->>ODMain: sent
```

Hosting does not mean loading code. Each plugin is its own APK, and ATAK loads each in its own class loader. They
share no classes and talk only over the bus. ODMain never runs a plugin's code, never parses, stores, relays or sends a
plugin's data, and sends no CoT for a hand-off.

Each works alone. A family plugin that gets no answer from ODMain within 500 ms keeps its own buttons, and ODMain
works with no family plugin installed.

## Next

- [Features](01-features.md): what ODMain does, and what is planned.
- [Integration guide](02-integration-guide.md): add your plugin to Send to… in five steps.
- [API reference](03-api-reference.md): every message and extra of the in-ATAK API, version 1.

## Words used here

| Word           | Meaning                                                                                        |
| -------------- | ---------------------------------------------------------------------------------------------- |
| ATAK           | The Android TAK client. ODMain targets ATAK 5.6 and 5.8.                                       |
| CoT            | Cursor on Target, the XML event every TAK client sends and draws.                              |
| APP-6D         | NATO's military symbol standard, with a 20-digit code for each symbol.                         |
| TAK Server     | The server that routes CoT between clients, by group.                                          |
| Data Sync feed | A TAK Server mission that keeps items for those who were offline when they were sent.          |
| Deploy App     | OpenDefence's enrolment service: it issues certificates and decides who is an admin.           |
| Family plugin  | Another OpenDefence ATAK plugin, such as ODMatrix, that can plug into ODMain.                  |
| Provider       | A family plugin that offers an action, or a thumb bar button, in ODMain.                       |
| Thumb bar      | ODMain's buttons in the map's bottom-left corner: the Inbox, family plugins' buttons, Markers. |
| AtakBroadcast  | ATAK's broadcast bus inside its own process. Plugins in ATAK talk over it.                     |
| ODMain's menu  | OpenDefence Main in ATAK's menu: this phone's settings and, for admins, the setup.             |
| ORBAT          | Order of battle: the operation's units, as the admin sets them up in ODMain.                   |
| My unit        | The ORBAT unit a user picks as their own in ODMain.                                            |
| Leader         | A user whose My unit has sub-units in the ORBAT.                                               |
| Side           | Friendly, our own side's units, or a contact side: Neutral, Unknown or Enemy.                  |
| Contact        | A mark of a contact side: something observed, not one of our own units.                        |
| TAK contact    | Another TAK user as ATAK shows them, with their callsign and position.                         |
| Stale          | Of a contact: older than the setup's stale time, 24 hours unless the admin sets another.       |
| Usual target   | A unit's one-tap Send to… destination, a feed or a role, set by the admin per unit.            |
| MGRS           | Military Grid Reference System: a position as a grid reference.                                |
| CASEVAC        | Casualty evacuation; a CASEVAC request asks for one.                                           |
