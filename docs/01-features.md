---
title: Features
nav_order: 2
---

# Features

What ODMain does. The [Overview](00-overview.md#words-used-here) explains the words used here.

## Marking

- **Markers:** one tool and one popup for every side, on ATAK's toolbar and the thumb bar. Its icon is the APP-6
  friendly frame, a plain rectangle. A side slider reads Friendly | Neutral | Unknown | Enemy, each side's APP-6 frame
  above its word in the side's colour: a rectangle, a square, a quatrefoil and a diamond. The popup opens on Unknown
  every time, on the type placed there last. Tap the symbol to pick another: for a contact, the setup's favourite
  types for that side, up to 12, then this phone's recent ones, and a search over every point symbol ATAK knows; for
  Friendly, a unit from the ORBAT, other types a row away. Then tap the map, or type an MGRS grid reference.
- **Sides:** Friendly brings back the friendly mark placed last. Its Unit, the ORBAT unit it belongs to, and its
  Owner, who keeps it, take the slot of the Activity row a contact unit, person, vehicle or drone has (moving, halted,
  digging in or firing), at the same height, so a side change from such a contact keeps the popup's size. Other
  contacts, such as positions, routes and areas, have no Activity row, so there Friendly adds the Unit | Owner row. An
  ORBAT unit has one mark: placing it again moves it. Back on a contact side, the contact is as it was left. In Edit, a
  contact's slider offers only the three contact sides, and an own mark has no slider, so no mark crosses between
  Friendly and a contact side.
- **Thumb bar:** buttons fixed to the map's bottom-left corner, within a thumb's reach, flush on ATAK's bottom bar and
  only as wide as they are, in two rows: the Inbox alone above; below, up to 5 family plugin buttons, ordered by
  provider id, each with the plugin's own icon and label, then Markers: 7 buttons at most. Each is an icon over its
  name, and no name gets smaller to fit. The bar never covers ATAK's own position readout in the map's bottom-right
  corner: where two rows cannot sit beside it, as upright with Finnish labels and two family plugin buttons on the bar
  (such as ODMatrix's Chat and ODVoice's Voice), it has one row, the Inbox at its left end, beside the readout. A family
  plugin's button that would leave no room for that upright is refused. Upright, while an ATAK pane is open under the
  map (such as Select Items, Tools, Quick Share or a plugin's pane), or pulled down with its handle still showing, the
  bar is one row on the map's bottom edge, left of the pane's handle so the handle stays free: the Inbox, the family
  plugin buttons that fit, then Markers. Family plugin buttons that do not fit leave the row, the last first, and come
  back when the pane closes. If even the Inbox and Markers do not fit beside the handle, the bar hides until the pane
  closes. Upright it stays where it is over ATAK's "Network Signal Derived" line. On a phone on its side, where the map
  is short, it never covers a pane's handle, that line or ATAK's zoom buttons: it has one row while a pane is open or
  where the Inbox would reach the zoom buttons. It hides while a sheet, draw mode, the pen or the firing-area editor is
  up.
- **Popup:** no title while placing. The side slider sits in the header beside ✕, as tall as ✕ so each frame fits over
  its word, each word on one line, smaller where it is too long. Cancel, MGRS and Place sit at the bottom; a line or an
  area is drawn, so it has no MGRS. A side change keeps the popup's top where it is, so the slider stays under the
  finger, as far as the popup can grow downward. In Edit, the header says where the mark stands, such as Edit, not sent.
  A contact's slider sits under it. A popup a plugin opens at a point (`P.MARK_OPEN`) sits at the bottom of the screen
  upright, and ODMain moves the map once so the point, with the circle of its `ce` round it, fills the map above the
  popup, at least 150 m across, or 600 m across without `ce`. Where the popup leaves the map no room, in its wide form
  on a phone's side or with less than 32 dp of map left, the map stays as it is. Resting on the bottom edge, that popup
  cannot grow downward: a side change that adds a row lifts its top by the row, the slider moves with it, and the popup
  can cover the point. ODMain draws no circle, the plugin does.
- **Phone on its side:** the popup keeps every control at full size, in two columns. The header row holds the side
  slider in its left half and Cancel, MGRS and Place in its right half, MGRS again only for a point.
- **Symbol details:** the size, an echelon or, on equipment and aircraft, a count; modifiers such as armoured or
  tracked; HQ, task force or dummy; the equipment type; the state, anticipated, present or destroyed; a name and a
  description.
- **Drones:** the airframe sets the APP-6D symbol, a vertical-takeoff UAV for a multirotor or a VTOL wing and a UAV
  for a wing, with an electric or a combustion engine as its type; what it carries or does is a modifier
  (reconnaissance, attack, drops bombs, jammer, relay or cargo), and so is its range (close, short, medium or long).
  Every TAK client draws them without ODMain.
- **Marker kinds,** on a second slider under the sides:
  - Unit: a unit, a person, a vehicle or a drone;
  - Position: such as a fighting or firing position with its firing area, a post, a checkpoint, a meeting point, a
    guard post, a patrol line, a minefield, a base or a signals link;
  - Route: a route, axis of advance, direction of attack or main supply route, and its march: the start (SP) and
    arrival (RP) thresholds, and halt, rest and assembly areas;
  - Area: a command or manoeuvre area, such as an objective or an engagement area, or a control line, such as a
    boundary or a phase line.
- **Lines and areas:** drawn with one finger, or corner by corner. A contact's positions, obstacles and movement are
  drawn too, in its side's colour.
- **After placing:** a card with Undo, Edit and Send to…, then one tap to the unit's usual target or, where the admin
  set none, to where this side's last mark went. A mark you have not sent says NOT SENT in yellow. Sent while no TAK
  server is connected, a mark waits on this phone and goes once one is.
- **Map labels:** a second line under each point and plain area ODMain draws: its age, Stale, where it stands (NOT
  SENT, Sent to a role, `Feed:` and the feed's name, the family plugin it was handed on to, or Local for someone
  else's mark not known to be in a feed) and who made it. A line, a route or an APP-6D area has no such line: only the
  card after placing says it is NOT SENT.

## Sharing

- **Send to…** on the radial menu and on the after-place card, with every destination in one list:
  - a Data Sync feed;
  - your unit's usual target;
  - an ATAK role, such as HQ or Medic;
  - a family plugin, such as ODMatrix's Chat… row.
- **Request** on the target button of ATAK's radial menu, on a mark or a drawn area that a fires plugin takes: a
  family plugin such as Indirect, Drones or Air tells ODMain which marks it takes, and ODMain offers nothing of its own,
  so with no such plugin there is no button. The Request sheet has a switch with one segment for each plugin that takes
  the item, the one you used last first; under it, whatever the chosen plugin says: its choices and a line of its own.
  Send makes the request for that plugin alone, with what you chose, and sends it to the `FIRES` feed, where the plugin
  reads it. Without that feed the sheet says so and Send is off. You see how the request is going under Sent in the
  Inbox, in the words of the plugin that took it. Made while no TAK server is connected, the request waits and goes
  once one is: the sheet says so under Send, its row under Sent says Waiting to send, and Cancel request on its card
  takes it back. A row that waited keeps the time asked. A request deleted from the feed reads Removed there until a
  newer answer comes. A request the feed did not confirm within 30 seconds online says so there, with how to join the
  feed again when it may have been left, and its card has Try again. A request stays under Sent for a day after the
  asking, also over an ATAK restart, with its latest answer, and comes back read.
- **Areas:** a plugin may take a closed drawing too, a rectangle, a circle, an ellipse or a closed freeform shape, so a
  request can cover an area, e.g. for a recon mission. The request's point is the area's centre. A mark or area you
  placed goes to the feed with the request.
- **Hand to** entries for a mark, in Send to… and on the Inbox's card, for family plugins that act on marks of that
  identity, such as fires on enemy marks.
- **Units for family plugins:** a family plugin can ask ODMain about the units of its ORBAT and have the user pick one.
- **Standard CoT:** every item is standard CoT that any TAK client draws, and every APP-6D symbol carries its code.
  What APP-6D has no graphic for, or ATAK cannot draw, such as a patrol line or a cable, is drawn plain. A fighting
  position is APP-6D's own, its firing area an outline of its own beside it, and a code-name point a point of interest
  that carries its code name.
  Items ODMain creates carry ATAK's own author stamp, set the way ATAK's own tools set it.

## Reading

- **Inbox** on the toolbar and the thumb bar, with a badge, showing:
  - enemy marks in bands, the closest first, and the closest mark first in each band: close, under 500 m; near you;
    and in your unit's area, its Friendly areas of operations and 1 km around its marks and its sub-units'. A selector
    under the Timelines row sets the order, Nearest threat as above or Newest: the same reports, older ones too, in one
    list, newest first, each with its distance where there is a fix. It is set per phone, and Nearest threat until set.
    A mark already stale when it reaches the phone is read from the start and listed once, with the older reports,
    unless it lies beyond every band; its copy under Received is read too: it never shows as new anywhere;
  - Reported by your unit, for a leader, once turned on in ODMain's settings: the present enemy reports that are not
    stale, counted by who first reported them, however they reached the phone, the leader's own included: one count
    per sub-unit, the first 10, one for the leader's unit itself, named as its HQ (`1K HQ` for company `1K`), and one
    for others, a later sub-unit's reports among them. Each count opens its reports, each naming the person who
    reported it and their unit;
  - a New strip, where a tile for something seen on an earlier day shows only its full time, in two lines,
    `291842B` over `DEC2026`;
  - a row read by looking at it for 1.5 s keeps its dot until the Inbox closes or Mark all read clears it, also when
    the list is filled again by the order or by Show n new;
  - Received and All received, by original author, CASEVAC requests included, never the point that carries a fire
    request or an answer, nor a card a family plugin hides on its map, known by their detail or their uid
    (`contract/README.md`, Carriers by uid); what you have not read there stays unread when ATAK restarts, for the
    same TAK server;
  - For you, with the rows a family plugin puts there: UAVOps's drone requests waiting for this phone, as
    `Drones: Bunker 2`, on the badge until UAVOps takes them out; a high-priority one alerts as Requests for me, and a
    tap opens the request in UAVOps; a row whose plugin gives it a tone has a stripe on its left edge and a faint tint,
    red for urgent, amber for missing or stale information, blue for a change and green for done; a mark of yours
    another device deleted from a feed, with who; your own deletes through Data Sync add no row;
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
  in ODMain's menu. It is 1 km until set.
- **Alerts:** a banner for new arrivals. No buzz… keeps ODMain from buzzing for 1, 4 or 8 hours; the badge and
  banners still show. The badge marks a close enemy.
  The Inbox's Alerts sheet sets each kind of arrival, and each feed, to Buzz, Banner or List only: until set, a close
  enemy buzzes and the rest show a banner. A buzz is long-short-long, on Android 8 and later; below Android 8 ODMain
  never buzzes, and shows the banner alone. A close enemy's buzz comes even through Do Not Disturb, which keeps every
  other buzz still. A phone set to silent stays still, and so does one whose Do Not Disturb
  lets only alarms or nothing through: Android sets its ringer to silent for those.
  The banner sits under ATAK's toolbar and never covers ATAK's compass, lock and zoom buttons: it starts right of
  them, or, where that leaves it too narrow, sits below them. Where below them it would cover the thumb bar, as on
  its side with a wide ATAK pane open, it stays beside them, narrower.
- **Timeline history:** how far back Timelines reach and read, 24 hours, 3 days or 7 days, set per phone in ODMain's
  menu. It is 7 days until set.
- **Timelines:** one left-to-right time axis as far back as Timeline history reaches, opened at now on the last 24 hours
  and fitted from their oldest change, with − and + or a pinch to zoom out to all of it; days before yesterday named by
  weekday, and every day change named, today at the axis's end where its midnight's time has no room or the axis shows
  days alone; a day with no room for its name, or one that would come within an em of the axis's end, is named by its
  weekday, then by its date (Fri, then 23). A lane for each of your feeds and Direct, the busiest first, each folded to
  one line until you unfold it: its name, how many changes are in view, a change of 3 times as 3, and a strip of ticks
  where they are; the phone remembers each lane's fold, and an ⓘ at the line's end opens the lane's info. A folded
  lane's strip is hatched before what has been loaded of it, or before a read's cap left older changes out, and with no
  change in view there its line says so after its status: Not loaded yet (Offline, Not loaded yet), Older not shown, or
  for Direct when it began, Nothing seen before 0914 today, or Nothing seen before 291307BNOV2026 on an earlier day. A
  lane kept unfolded always keeps its fold arrow. Unfolded, each change is one pill at its time, its symbol (its plain
  glyph where it has none) and short name, the name before the symbol where there is room only there, and under the
  name, very small, who added it (By ALFA-2, By you; in Finnish, Merk. ALFA-2, Oma merkintä), for a line, an area or a
  route known only from its feed's history who first added it, you where this phone first added it; a small dot on a new
  item's symbol, a − on a removed one's, up to 2 rows a lane upright and 3 on its side. Older marks that crowd give up
  their names first, and only changes whose symbols would touch merge into a count mark: its newest item that was not
  removed, its name where it fits, and always +4. It lists them, each with who added it on a small line of its own.
  Lanes keep their height as they scroll and zoom. A tap on a change, or on a row of a count mark's list, opens its
  details over Timelines: who added it, when it was observed, its MGRS and how far and which way it is from you, its
  status, and a small picture of where it is from you, north up, a square beside the facts upright, its rings' distances
  clear of the north mark, your dot and the item: a point as its symbol, a line or an area as itself, in its map colour,
  or by its plain glyph where only its place is known, left out where it would measure nothing, without a position fix.
  ODMain draws it itself: ATAK's only picture of an area, its imagery capture, reads imagery files on a background
  thread and shows no marks. Close and go to closes Timelines, flies the map to the item and opens its card. It takes
  the Inbox's place while open and keeps still: a change that arrives shows Update, which brings it up to now:
  - a feed's history, read from TAK Server, read only, without the points that carry fire requests and answers or the
    cards a family plugin hides. The reads in the background, at every start and every 2 minutes, ask for the last day
    at most, and an hour after an answer too large to read. A lane reads further back, as far as Timeline history
    reaches, only as you unfold it or scroll or zoom back past what was read, once each time Timelines open, one read at
    a time, and those not yet sent are dropped as Timelines close; an answer too large, or two failed reads in a row,
    makes its next such read ask for 3 days, then none. A folded lane shows only what was read, and a lane says while it
    reads and where older changes are not shown; a feed's lane with no change in what was read still unfolds, to read
    further back, while Timeline history reaches past it. Older changes join the lanes where they stand, in the
    Timelines open as they come in, once no finger is on the lanes and they are still; a newer one that comes with them
    still waits for Update. The Inbox lists the last day;
  - a Direct timeline of what reached you directly, kept for 7 days across restarts and shown as far back as Timeline
    history reaches;
  - Data Sync's own timeline, opened from a feed or a feed item, where Data Sync is loaded.

## Setup and admin

- **Admins from Deploy App:** the admins are the users Deploy App promoted to admin. ODMain asks TAK Server, which
  knows them as admins.
- **Admin setup:** an admin sets up the operation in the admin section of ODMain's menu, which only admins see, and
  publishes it from their phone to TAK Server. Every phone fetches it shortly after start, when ODMain's menu opens,
  and when Markers opens if the last fetch is more than 15 minutes old. Until one is published, phones use the
  built-in setup, with a Finnish rifle company as an example ORBAT that no user takes as their unit. It holds:
  - the favourites for each side, up to 12 each;
  - the ORBAT, up to 500 units;
  - each unit's usual targets, the first its one-tap target in Send to… and the next its alternative;
  - the feeds each unit follows;
  - the family plugins' settings, such as UAVOps's Drone quotas: each shows to an admin whose phone runs that plugin;
  - the time after which a contact is stale: the admin picks 6 or 12 hours, 1, 2 or 7 days, and a setup from a
    template may hold any value from an hour to 30 days.
- **My unit:** each user picks their own unit in ODMain from the published ORBAT. Until one is published, My unit says
  that no units are published for this server yet, and no unit is used, not even one picked from the built-in ORBAT
  by an earlier ODMain. When the phone takes a new setup, a card on the map says so and names the user's unit in it,
  or who published it when someone else did before; when the new setup does not hold the user's unit, the card asks
  them to pick it again.
- **Another TAK server:** ODMain takes its setup from the first TAK server it calls. When the user says to use
  another one in ODMain's menu, the old server's setup is no longer used: until the phone takes the new server's
  setup, it uses the built-in one, and My unit says that no units are published for this server yet. When the new
  server's first setup arrives, My unit is cleared and a card on the map asks the user to pick it: no unit carries
  over from the old server. If the user goes back to the old server before the phone took the new server's setup,
  the old setup and My unit come back at once.
- **Feeds to follow:** the admin lists, per unit, the feeds its users should follow. A unit follows the feeds listed
  for it, the feeds among its usual targets and the feeds listed for every unit above it. Each phone checks its
  unit's feeds and, when one is not subscribed, the Inbox and ODMain's menu say so. Their Feeds sheet opens Data
  Sync, where the user subscribes. ODMain itself never subscribes.
- **Reported by your unit:** the leader's counts by sub-unit at the top of the Inbox, off until turned on, set per phone
  in ODMain's menu. It shows only where your unit is set and has sub-units.
- **Map wash-out:** lay 25, 50 or 75 % white over the map so that marks stand out on busy imagery, set per phone in
  ODMain's menu.
- **ATAK's settings:** OpenDefence Main in ATAK's Settings > Tool Preferences sets this phone's own settings, the
  same as ODMain's menu: My unit, the map's wash-out, Enemy near me, Timeline history and Reported by your unit. Its
  Help opens the user manual, where the build carries it.

## Known limitations

- Data Sync's own timeline opens at a feed only for a feed Data Sync lets this user write. For a feed this user only
  reads, or a name two feeds share, it shows every feed.

## Not in ODMain

A feature that needs its own backend is its own plugin: chat and calls are in ODMatrix, voice is in ODVoice, drone
video is in UAVOps, which plays it in ATAK's own player, and sensors belong in a plugin of their own. Each can plug
into ODMain through the [in-ATAK API](03-api-reference.md).
