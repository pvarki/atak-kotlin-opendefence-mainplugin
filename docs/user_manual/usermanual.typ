// OpenDefence Main user manual. Only its content is in this repo: formatting.typ, the logo and the fonts are
// OpenDefence's template in python-tpp-preflight, which its tpp-manual action adds when the release builds the PDF
// into each TPP zip (MAINTAINING.md, Release; docs/user_manual/README.md says how to write it).
#import "formatting.typ": *

// Screenshots (images/) sit beside the text they belong to, as in the ATAK plugin manuals: text on the left, cropped
// captures on the right in a column of the given width share. Stacked, each is scaled to fit its share of the height
// (`shares`, equal by default); with `row: true` they stand side by side.
#let with-shots(body, width: 40%, height: 80%, row: false, shares: none, ..paths) = layout(size => {
  let paths = paths.pos()
  let n = paths.len()
  let shares = if shares == none { paths.map(_ => 1 / n) } else { shares }
  let shot(path, w, h) = box(
    width: w,
    height: h,
    align(center + horizon, image(path, fit: "contain", width: 100%, height: 100%)),
  )
  let shots = if row {
    let w = (size.width * width - 0.8em * (n - 1)) / n
    grid(columns: n, column-gutter: 0.8em, ..paths.map(path => shot(path, w, size.height * height)))
  } else {
    let free = size.height * height - 0.8em * (n - 1)
    stack(spacing: 0.8em, ..paths.zip(shares).map(((path, share)) => shot(path, 100%, free * share)))
  }
  grid(
    columns: (1fr, size.width * width),
    column-gutter: 1.5em,
    body, shots,
  )
})

#show: userguide.with(
  plugin-name: "OD Main",
  plugin-version: "0.0.0",
  platform: "ATAK",
  platform-version: "0.0.0",
)

#tak-slide[
  = Overview

  #with-shots(
    [
      OpenDefence Main (OD Main) makes the common things in ATAK fast: mark what you see, send it where it belongs and
      read what arrived, in a few taps, with gloves on.

      - *Markers* places a unit, a position, a route or an area with its APP-6D symbol.
      - *Send to…* sends a mark to a Data Sync feed, your unit's usual target, an ATAK role or another OpenDefence
        plugin.
      - *Inbox* shows what arrived: new arrivals first, then enemy marks, closest or
        newest first.
      - *Request* asks another OpenDefence plugin, such as OD UAVOps, to act on a mark.

      Every mark is standard Cursor on Target (CoT), and every APP-6D symbol carries its code, so plain ATAK, WinTAK and iTAK users,
      allies included, see it without OD Main. A few items with no APP-6D graphic, such as a patrol line, show as plain
      lines.

      == The Thumb Bar

      OD Main's buttons sit in the map's bottom-left corner, within your thumb's reach: *Inbox* on top; below it,
      other OpenDefence plugins' buttons (here *Chat*, *Drones*, *Voice*) and *Markers*. The bar hides while the
      Markers popup or the pen is open. With the device upright and a pane open, the bar is one row beside the pane's
      handle. Buttons that do not fit there come back when you close the pane.
    ],
    "images/m1-thumbbar.png",
  )
]

#tak-slide[
  = Placing a Mark

  #with-shots(
    [
      + Tap *Markers*. The popup opens on *Unknown*, with the type you placed there last.
      + Pick the side on the slider at the top: *Friendly*, *Neutral*, *Unknown* or *Enemy*.
      + Pick the kind under it: *Unit*, *Position*, *Route* or *Area*.
      + Tap the symbol to change it, or set *Size*, *Modifiers* and *Equipment* around it.
      + Tap *Place*, then tap the map. Swipe on the map instead of tapping to give a moving mark its direction and speed.

      To place a point by its grid reference, tap *MGRS*, type it and tap *OK*, then *Place*.

      Under the symbol, set what you saw: *Anticipated*, *Present* or *Destroyed*, and for a unit what it is doing:
      *Moving*, *Halted*, *Digging in* or *Firing*. The name field and the description are optional; the description
      starts with the date-time group, such as `301430BNOV2026`.
    ],
    "images/m2-popup.png",
  )
]

#tak-slide[
  = Symbols and Modifiers

  #with-shots(
    [
      Tap the symbol to pick another. For a contact you get the favourite types your admin set for that side, then
      the ones this device placed recently, and a search over every point symbol ATAK knows. For *Friendly* you pick a
      unit from your ORBAT, or *Other type or search…* for any other symbol. Each ORBAT unit has one mark: placing it
      again moves it. A *Friendly* mark also has *Unit*, the unit it belongs to, and *Owner*, the callsign that keeps it
      up to date: you by default, a TAK contact, or *…* to type one. While your own unit is not set, or is no longer in
      the ORBAT, *Unit* says *Pick your unit*, and the unit you pick there becomes your own. Until your admin publishes
      a setup, there are no units to pick.

      *Modifiers* adds what is seen of it, such as armoured, wheeled or tracked, and, except on *Unknown*, an HQ, a
      task force or a feint or dummy. *Size* sets the echelon, or how many on equipment and aircraft.

      == On Its Side

      With the device on its side, the popup shows every control at full size in two columns. The top row holds the
      side slider, *Cancel*, *MGRS* (for a point only) and *Place*.
    ],
    width: 50%,
    row: true,
    "images/m3-symbols.png",
    "images/m4b-friendly-orbat.png",
  )
]

#tak-slide[
  = Drones

  #with-shots(
    [
      Mark a drone by what you see and hear, not by its model. Pick *UAV* from the symbols, then:

      - *Equipment* sets the airframe. *Multirotor* and *VTOL wing* make it a vertical-takeoff UAV; *Wing / electric*
        and *Wing / combustion* a winged UAV. The airframe, and for a winged UAV the engine you heard, is written
        beside the symbol.
      - *Modifiers* sets what it carries or does: *Reconnaissance* for a camera, *Attack* for a strike or FPV drone,
        *Drops bombs*, *Jammer*, *Relay* or *Cargo*, and its reach: *Close*, *Short*, *Medium* or *Long range*.
      - *Size* sets how many, which shows before the name, such as `3× FPV`.

      These are APP-6D's own fields, so every TAK client draws them the same way.
    ],
    "images/m4a-modifiers.png",
    height: 82%,
  )
]

#tak-slide[
  = Positions, Routes and Areas

  #with-shots(
    [
      *Position*, *Route* and *Area* place control measures: posts, checkpoints, fighting and firing positions,
      obstacles, a route and its march, a direction of attack, a main supply route, areas of operations, objectives
      and phase lines.

      + Tap *Position*, *Route* or *Area*, tap the symbol to pick the item in the sheet, then tap *Place*.
      + For a point, tap the map. For a line or an area, draw it with one finger or tap its corners; two fingers
        move the map while you draw. A fighting position is drawn as its front line.
      + When the drawing is complete, tap *Done*. *Undo* takes back the last corner; *Cancel* drops the drawing.

      A fighting, firing or anti-tank position asks for its firing area next, unless you turned *Firing area* off: drag
      *L* and *R* to the limits of fire and *Range* to how far it reaches; *Flip* turns it to the other side and *No
      range* removes the limit. Then tap *Done*, or tap *Skip*. On your own side a fighting position then asks for its
      *Y-point*, where the unit gathers. A *Code-name point* (PP) marks a place you call by its code name on the radio.
      The enemy's positions, obstacles and movement are drawn in the enemy's colour. Without a name, a direction of
      attack is labelled HS (Finnish for direction of attack) and a main supply route MSR; on your own side your
      unit's label follows, such as HS 1J.
    ],
    width: 50%,
    row: true,
    "images/m5-kinds.png",
    "images/m5c-draw-hint.png",
  )
]

#tak-slide[
  = After Placing

  #with-shots(
    [
      A card shows the mark you placed: *Undo*, *Edit* and *Send to…*. *Undo* removes it, and *Put back* brings it
      back. *Edit* changes it; tap *Save*. A mark you have not sent says *NOT SENT* in yellow on the card, and on the
      map for points and plain areas. A mark shared to another plugin, such as a chat in OD Matrix, says *Shared ✓* on
      the card and "Shared: ODMatrix" on the map; *Send to…* still offers the feeds. The diamond on a mark's radial menu
      opens its card again, and the trash can removes it.

      == Send to…

      Tap *Send to…* on the card, or the share icon on the mark's radial menu. The list has every place it can go:

      - a Data Sync feed;
      - your unit's usual target, set by your admin;
      - an ATAK role, such as HQ or Medic;
      - another OpenDefence plugin, such as OD Matrix (*Chat…, ODMatrix*).

      Beside *Send to…* the card also offers one tap to your unit's usual target, such as *→ HQ*, or, where your admin
      set none, to where your last mark of that side went. While a send is on its way the card says "sending…"; if
      the server does not confirm it, the card says "not confirmed" and the button becomes *Try again*. If you may have
      left the feed in Data Sync, the card says to join it again there before you try again. A change to a sent mark
      made with no TAK server goes once one is connected: *Edit* says so, and so does the card.
    ],
    "images/m6-card.png",
    "images/m7-sendto.png",
  )
]

#tak-slide[
  = Requests

  #with-shots(
    [
      Another OpenDefence plugin can take requests on a mark or a drawn area, such as OD UAVOps for drones. Then the
      crosshair button on the mark's radial menu opens *Request*. With no such plugin installed, there is no button.

      + Tap the mark, then the crosshair button.
      + If more than one plugin takes it, pick the plugin on the switch at the top. With one, its name heads the
        sheet (here *Drones*).
      + Fill in what the plugin asks, such as *Ask for*, *Priority* and *To*, and tap *Send*. The sheet shows
        your quota: the requests you have left today, or "You hold no quota".

      The request goes to the `FIRES` feed, where the plugin reads it. Without that feed the sheet says "No feed FIRES"
      and *Send* is greyed out. A mark or area you placed goes to `FIRES` with the request. How the request is going
      shows under *Sent* in the Inbox, in the words of the plugin that took it. With no TAK server connected, the
      request waits and goes once one is: its row says "Waiting to send". To take it back, tap the row, then *Cancel
      request*. If the feed does not confirm the request within 30 seconds, the row says "FIRES did not confirm this
      request". Tap it, join the feed again in Data Sync if you left it, then tap *Try again*. The row stays under
      *Sent* for a day after you asked, also after ATAK restarts. A request no plugin took within 120 minutes reads
      "Lapsed", and so does one opened again after that. A request deleted from the feed reads "Removed" until a newer
      answer comes.

      A closed drawing, such as a rectangle or a circle, can be requested too, for example for a recon mission.
    ],
    "images/m12-request.png",
  )
]

#tak-slide[
  = Inbox

  #with-shots(
    [
      Tap *Inbox* on the thumb bar. New arrivals sit on top, then *Timelines*. Next come *For you* and *Sent*, then enemy
      marks by distance: close, under 500 m; near you; and in your unit's area. *Received* comes last. Without GPS,
      distances are from the last known position or one you set by hand. A new arrival from an earlier day shows its full
      time on its tile, in two lines, and nothing else.

      Tap a card to fly the map to the item; *‹ Back* returns to the Inbox. *Mark all read* clears the new arrivals.
      A row you look at for a moment counts as read; its dot stays until you close the Inbox or tap *Mark all read*.
      What you have not read under *Received* stays unread when ATAK restarts.
    ],
    "images/m8-inbox.png",
  )
]

#tak-slide[
  == Order and Rows

  Under *Timelines*, *Nearest threat* and *Newest* set the order of the enemy marks. *Nearest threat* groups them
  by distance, the closest first in each group. *Newest* lists them all in one list, older ones too, the newest first,
  each with its distance. The device remembers the choice. A mark that is already old when it reaches you is read from
  the start and listed once, with the older reports, unless it is outside all three groups. Its copy under *Received*
  is read too: it never shows as new.

  *For you* also lists what another plugin asks of this device, such as an OD UAVOps drone request waiting for you; tap
  it to open it in that plugin. A high-priority one alerts you; *Alerts → Requests for me* sets how. When a feed is
  deleted from the TAK server, *For you* says so in one row, with how many of your marks went with it.

  A stripe and a faint tint on a row tell what it is about: red needs action now, amber is missing or old information,
  blue is a change and green is done.

  A leader can also show *Reported by your unit* at the top of the Inbox: the present enemy reports counted by the
  sub-unit that reported them. It is off until you turn it on in the settings.

  == Alerts

  A banner shows new arrivals, and a close enemy makes the device vibrate. *Alerts* sets each kind of arrival to
  *Buzz*, *Banner* or *List only*. *No buzz…* keeps OD Main silent for 1, 4 or 8 hours; the badge and banners still
  show. *Buzz on* ends it early.
]

#tak-slide[
  = Timelines

  #with-shots(
    [
      Tap *Timelines* in the Inbox. Each of your feeds, and *Direct* for what reached you directly, is a lane along one
      time axis. Tap a lane to unfold it; tap a change to see who added it, when and where it is from you.

      Pinch, or tap *−* and *+*, to zoom. *Close and go to* flies the map to the item. A change that arrives while
      Timelines are open shows *Update*.

      How far back Timelines reach is set with *Timeline history* in Settings: 24 hours, 3 days or 7 days.
    ],
    "images/m9-timelines.png",
  )
]

#tak-slide[
  = Your Unit and Feeds

  #with-shots(
    [
      Pick your own unit once: tap *Set your unit to watch its area* in the Inbox, or *My unit* in the settings. Your
      unit sets which area the Inbox watches and which feeds you should follow. *No unit* clears it. Units come from
      your admin's ORBAT: until your admin publishes a setup, there is none to pick.

      When a feed your unit should follow is not subscribed, the Inbox and OD Main's menu say so; tap that line to open
      *Feeds*, then subscribe in ATAK's Data Sync. If a feed needs an invite, ask your leader. OD Main never
      subscribes for you.

      When your admin publishes a new setup, a card on the map says so. If your unit is no longer in it, pick it again.
    ],
    "images/m10-unit.png",
    height: 90%,
  )
]

#tak-slide[
  = Admin

  Admins are the users your enrolment service made admins. Only they see the admin section in OD Main's menu.

  An admin sets up the operation and publishes it to the TAK server: the ORBAT, up to 500 units; the favourite
  symbols, up to 12 for each side; each unit's usual targets; the feeds each unit follows; and when a contact turns stale.
  Other plugins' settings, such as OD UAVOps' drone quotas, show here too, to an admin whose device runs that plugin.
  Every device fetches the setup shortly after start, when OD Main's menu opens, and when Markers opens if the
  last fetch is more than 15 minutes old. Until a setup is published, devices use the built-in one. If OD Main asks
  to take its setup from another TAK server and you tap *Use*, the old server's setup no longer applies. Until the new
  server has a setup, your device uses the built-in one and has no unit of yours. Once it has one, a card asks you to
  pick your unit again.
]

#tak-slide[
  = Other OpenDefence Plugins

  OD Main is the host for the other OpenDefence plugins, such as OD Matrix for chat, OD Voice for voice and OD UAVOps for drones. They put
  their buttons on the thumb bar, their rows in *Send to…* and, for OD UAVOps, the crosshair *Request* button on a mark's radial menu. A tap hands the item over as you saw it; everything
  after that is the other plugin's own screen.

  OD Matrix and OD Voice also work alone, with their own buttons; OD UAVOps needs OD Main. OD Main works with none
  of them installed.
]

#tak-slide[
  = Settings

  #with-shots(
    [
      Open ATAK's _Settings → Tool Preferences → Specific Tool Preferences → OD Main Preferences_, or
      *OpenDefence Main* in ATAK's menu (Tools). Both set the same things on this device:

      #table(
        columns: (auto, 1fr),
        stroke: none,
        [*My unit*], [Your unit in the ORBAT, or *No unit*.],
        [*Wash out the map*], [Off, or lays 25, 50 or 75 % white over the map so marks stand out on busy imagery.],
        [*Enemy near me*], [What the Inbox counts as near: 1 km, 10 km or *Own distance…*, 1 to 50 km.],
        [*Timeline history*], [How far back Timelines reach: 24 hours, 3 days or 7 days.],
        [*Reported by your unit*], [For a leader: counts by sub-unit at the top of the Inbox. Off until you turn it on.],
        [*User manual*], [Opens this guide.],
      )
      The settings page also has a read-only *Operation* section: the operation-wide settings of the other
      OpenDefence plugins on this device, such as OD UAVOps' quotas, with the value from the published setup or the
      plugin's default. For an admin, *Edit for the operation…* opens the admin section (see Admin).
    ],
    "images/m11-prefs.png",
  )
]

#tak-slide[
  = Messages

  #table(
    columns: (auto, 1fr),
    stroke: none,
    table.header([*Message*], [*What to do*]),
    [NOT SENT], [The mark is only on this device. Tap *Send to…* on its card.],
    [↑ \<feed\>, goes when connected], [No TAK server is connected. The mark goes to the feed once one is.],
    [ODMain can't show this mark as it is now.], [OD Main can't tell what this mark is from its symbol code or type.
      Edit it in ATAK's own details.],
    [Save goes to \<feed\> when connected], [No TAK server is connected. Tap *Save*; the change goes once one is.],
    [↑ \<feed\>, the change goes when connected], [The change waits on this device until a TAK server is connected.],
    [! \<feed\>, change not confirmed], [Check Data Sync, then tap *Try again*.],
    [Not an MGRS coordinate], [Check the grid reference you typed.],
    [An area needs three corners, not in a row.], [Draw the area again with at least three corners.],
    [No elevation data here: set the limits. The area gets no fill.], [Drag *L* and *R* by hand; the firing area is
      drawn without fill.],
    [Data Sync is not loaded on this phone.], [Load the Data Sync plugin in ATAK's *Plugins*.],
    [No feed you can send to. Ask your leader to add you to one.], [Ask your leader for an invite to a feed in Data
      Sync.],
    [Not sent: \<feed\> doesn't take it now.], [Check that you are subscribed to the feed in Data Sync, then send again.],
    [No TAK server is connected: a role reaches only phones online now.], [Connect ATAK to the TAK server, or send
      anyway to the devices on your network.],
    [Nobody here holds a role you can send to.], [No one online holds an ATAK role. Send to a feed instead.],
    [\<plugin\> is not available], [The other OpenDefence plugin is not installed or not loaded. Check ATAK's
      *Plugins*.],
  )
]

#tak-slide[
  == Requests, Inbox and Setup

  #table(
    columns: (auto, 1fr),
    stroke: none,
    table.header([*Message*], [*What to do*]),
    [No feed FIRES], [Subscribe to the `FIRES` feed in Data Sync, or ask your leader for an invite.],
    [No TAK server connected. The request goes when one is.], [You can still send. The request waits on this device and
      goes once ATAK connects to a TAK server.],
    [Waiting to send], [No TAK server is connected. The request goes to FIRES once one is.],
    [Not sent], [The request never reached FIRES: the feed was gone or it waited too long. Ask again.],
    [\<feed\> did not confirm this request. If you left it, join it again in Data Sync.], [Join the feed again in Data
      Sync if you left it, then tap *Try again*.],
    [No GPS: distances are from the last known or a set position.], [Wait for a GPS fix, or set your position by
      hand.],
    [Offline \<how long\>: new reports can't reach you.], [Reconnect to the TAK server. Reports arrive once you are online.],
    [Nobody with \<role\> is online. A feed reaches people later.], [Send to a feed instead, or try again later.],
    [\<feed\> not confirmed], [The server has not confirmed the send. Check Data Sync, then tap *Try again*.],
    [! \<feed\> did not confirm your last send. If you left it, join it again in Data Sync.], [Tap *Try again*. If you
      left the feed, join it again in Data Sync first.],
    [You are not an admin on this server], [Only admins can publish a setup.],
    [Connect to the TAK server to publish], [Connect ATAK to the TAK server, then publish again.],
    [No units are published for this server yet], [Ask your admin to publish a setup.],
  )
]
