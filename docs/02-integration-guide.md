---
title: Integration guide
nav_order: 3
---

# Integration guide

Add your plugin to ODMain's Send to… menu. In five steps you build a **provider**: a plugin that offers one
destination, takes the item when the user taps it, and reports back, as ODMatrix does to share an item into a Matrix
chat.

## Before you start

- Your plugin is an ATAK 5.6, 5.7, 5.8 or 5.9 plugin, so it runs in ATAK's process, as ODMain does.
- It does not depend on ODMain. There is no library to add, no shared class and no manifest entry: plugins load in
  separate class loaders and talk only over `AtakBroadcast`, ATAK's in-process bus.
- Choose a **provider** id, such as your package name (`com.example.atak.drone`), and a **topic** for the action
  (`drone-task`).

## How it works

Your plugin makes a **key** at each start, and ODMain makes a **nonce**. Your OFFER and WITHDRAW echo ODMain's nonce.
ODMain's HANDOFF echoes your key, and your result sends it back with the hand-off's `call`. So each side can drop a
message that lacks its token. PING and DISCOVER carry no echo: take the nonce only from the reply to your own latest
PING.

```mermaid
sequenceDiagram
  participant P as Your plugin
  participant O as ODMain
  actor U as User
  Note over P: start: new key
  P->>O: PING (id)
  O-->>P: PING.result (id, v, vmin, nonce)
  P->>O: HANDOFF_OFFER (nonce, key, label…)
  Note over O: later, e.g. when the ODMain menu opens
  O->>P: HANDOFF_DISCOVER (nonce)
  P->>O: HANDOFF_OFFER again
  U->>O: taps your row in Send to…
  O->>P: HANDOFF (key, call, item)
  P-->>O: HANDOFF.result open (call, key)
  Note over P: your screen, your send
  P-->>O: HANDOFF.result sent or cancel
  Note over P: stop or sign-out
  P->>O: HANDOFF_WITHDRAW (nonce)
```

## Step 1: Listen on ATAK's bus

Register one receiver for the three messages ODMain sends to you. Do it at runtime on `AtakBroadcast`, never as an
Android system broadcast.

```kotlin
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.atakmap.android.ipc.AtakBroadcast
import java.util.UUID

private const val API = "fi.opendefence.atak.main.api."
const val PING = API + "PING"
const val PING_RESULT = "$PING.result"
const val DISCOVER = API + "HANDOFF_DISCOVER"
const val OFFER = API + "HANDOFF_OFFER"
const val WITHDRAW = API + "HANDOFF_WITHDRAW"
const val HANDOFF = API + "HANDOFF"
const val RESULT = "$HANDOFF.result"

const val PROVIDER = "com.example.atak.drone"
const val TOPIC = "drone-task"

private val handler = Handler(Looper.getMainLooper())
private var key = "" // yours, new at each start
private var pingId = "" // the id of your latest PING: only its reply counts
private var nonce: String? = null // ODMain's, from that reply; null while ODMain is absent
private val absent =
    object : Runnable {
        override fun run() {
            nonce = null
        }
    }

fun start() {
    key = token()
    val filter = AtakBroadcast.DocumentedIntentFilter(PING_RESULT)
    filter.addAction(DISCOVER)
    filter.addAction(HANDOFF)
    AtakBroadcast.getInstance().registerReceiver(receiver, filter)
    ping()
}

private val receiver =
    object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                PING_RESULT -> replied(intent)
                DISCOVER -> if (nonce != null && intent.getStringExtra("nonce") == nonce) offer() else ping()
                HANDOFF -> handoff(intent)
            }
        }
    }

private fun send(action: String, extras: Map<String, String>) =
    AtakBroadcast.getInstance().sendBroadcast(Intent(action).apply { extras.forEach { (k, v) -> putExtra(k, v) } })

/** 32 lower-case hex characters from a cryptographic random source. */
private fun token() = UUID.randomUUID().toString().replace("-", "")
```

Every value is a String extra. Read each extra by name with `getStringExtra`, and never read a Parcelable or walk the
Bundle.

## Step 2: Find ODMain

PING with a fresh token as `id`, and take the `nonce` only from the reply to your latest PING. No reply within
500 ms means ODMain is absent: keep your own buttons.

```kotlin
private fun ping() {
    pingId = token()
    handler.removeCallbacks(absent)
    handler.postDelayed(absent, 500)
    send(PING, mapOf("v" to "1", "id" to pingId))
}

private fun replied(intent: Intent) {
    val v = intent.getStringExtra("v")?.takeIf(VERSION::matches)?.toInt() ?: return
    val vmin = intent.getStringExtra("vmin")?.takeIf(VERSION::matches)?.toInt() ?: return
    val got = intent.getStringExtra("nonce")?.takeIf(TOKEN::matches) ?: return
    if (intent.getStringExtra("id") != pingId || 1 !in vmin..v) return
    handler.removeCallbacks(absent)
    nonce = got
    offer()
}

/** Whether ODMain answered the latest PING. It asks again, so that the next menu knows. */
fun answering(): Boolean = (nonce != null).also { ping() }

private val VERSION = Regex("[1-9][0-9]{0,2}")
private val TOKEN = Regex("[0-9a-f]{32}")
```

Call `answering()` each time you build your own radial menu, and show your own button only when it returns false.

## Step 3: Offer your action

Send one OFFER per topic. `where=send` makes it a row in Send to…, and `any=1` offers it on every item that menu
lists, not only marks of `ids`. Repeating an offer ODMain already holds costs nothing.

```kotlin
private fun offer() {
    val held = nonce ?: return
    send(
        OFFER,
        mapOf(
            "v" to "1",
            "provider" to PROVIDER,
            "topic" to TOPIC,
            "label" to "Drone task", // the row reads "Drone task, Drone"
            "app" to "Drone",
            "symbol" to "10031000000000000000",
            "ids" to "hunf",
            "where" to "send",
            "any" to "1",
            "ver" to "1.0.0",
            "nonce" to held,
            "key" to key,
        ),
    )
}
```

`symbol` and `ids` are required even with `where=send`: an ODMain that does not know `where` ignores it, as it ignores
any extra it does not know, and shows the offer as a Hand to entry for the marks of `ids` instead.

## Step 4: Take the hand-off

Act only on a HANDOFF that carries your own provider, topic and key. Reply `open` within 3 seconds, or `refused`
instead. After `open`, reply one of `sent`, `cancel` or `refused`.

```kotlin
private fun handoff(intent: Intent) {
    if (intent.getStringExtra("v") != "1" ||
        intent.getStringExtra("provider") != PROVIDER ||
        intent.getStringExtra("topic") != TOPIC ||
        intent.getStringExtra("key") != key
    ) {
        return
    }
    val call = intent.getStringExtra("call")?.takeIf(TOKEN::matches) ?: return
    val uid = intent.getStringExtra("uid")?.takeIf(UID::matches) ?: return
    result(call, "open")
    showSheet(uid, onSent = { result(call, "sent") }, onCancel = { result(call, "cancel") }) // placeholder: your screen
}

private fun result(call: String, state: String) =
    send(RESULT, mapOf("v" to "1", "call" to call, "key" to key, "state" to state))

private val UID = Regex("[A-Za-z0-9._:-]{1,64}")
```

The HANDOFF also carries the item as the user saw it: its type, symbol, name, position and time (see the
[API reference](03-api-reference.md#handoff)). You may look the live item up by `uid` instead. Reply `refused` when it
is gone, or when it is the user's own marker, a TAK contact or a machine's track (an `a-…` whose `how` starts `m-`).

## Step 5: Withdraw

Withdraw on stop and on sign-out. Offering again later is normal: your row goes, then comes back.

```kotlin
fun stop() {
    nonce?.let { send(WITHDRAW, mapOf("v" to "1", "provider" to PROVIDER, "topic" to TOPIC, "nonce" to it)) }
    AtakBroadcast.getInstance().unregisterReceiver(receiver)
    handler.removeCallbacks(absent)
    nonce = null
}
```

> **Tip:** keep the message checks in plain Kotlin, outside the Android code, and pass `intent::getStringExtra` in, so
> that plain unit tests can run them.

## Rules for every provider

- **One entry per item.** While ODMain answers PING, add no radial button or after-place entry of your own to an item
  that Send to… lists: one with a valid uid that is a point (`a-…`, `b-m-p-…`), a drawing (`u-d-…`), a range and
  bearing line (`u-rb-a`) or a route (`b-m-r`), and not the user's own marker, a TAK contact or a machine's track. On
  other items, keep your own.
- **Keep your own selection UI.** With `where=send`, show the destination picker you show without ODMain, where one
  tap sends. Ignore taps on it for its first 500 ms, and confirm every send on screen.
- **One request per mark.** On a second hand-off for a mark that already has an open request, open that request, never
  a blank form.
- **Trust no message.** Validate every message from ODMain as ODMain validates yours. Nothing on the bus identifies
  its sender.
- **No secrets on the bus.** Other code in ATAK's process can read every broadcast. Never put credentials, signing
  keys or message content in an extra: the only tokens on the bus are `nonce`, `key` and `call`. Never log a token,
  and never copy the bus out of ATAK's process.

## Hand to entries

An offer without `where` is a Hand to entry, in Send to… and on the Inbox's card, for the point marks whose identity
is in `ids`, such as `h` for hostile.
It suits an action that starts a task about a mark, rather than a share. Its sheet has stricter rules:

- show the snapshot's target block first, as ODMain's chooser shows it: the mark's symbol, its name, who added it, how
  long ago it was seen and its MGRS ([the contract](../contract/IN-ATAK.md#the-chooser-and-its-target-block) has the
  details); and act on the snapshot;
- if the live mark has moved more than 50 m since the tap, make the user choose between the two positions;
- block Send while the mark is gone, or while its identity is no longer one you take;
- put Send on the right and make it strong, ignore its taps for the first 500 ms, disable it at the first tap, and
  keep Cancel apart from it;
- never close a sheet that can send on a touch outside it, and confirm every send on screen;
- follow the OpenDefence family look: dark sheets, targets of at least 44 dp, Cancel always on screen, and the map
  dimmed 45 % behind the sheet.

## Test it

1. Install ODMain and your plugin, both built for the same ATAK line, on a developer build of that ATAK.
2. Place a mark, open its radial menu and tap Send to…, the share sign. Your row reads `<label>, <app>`.
3. Tap it: your screen opens.
4. Uninstall ODMain, then open an item's radial menu twice. From the second time on, your own button is back.

## Troubleshooting

| Symptom                        | Likely cause                                                                                                                                                                                                                                                                                                                                                |
| ------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Your row never shows           | ODMain dropped the offer: its `nonce` is not from the reply to your latest PING; an extra is missing or malformed; `where` is not `send`, `any` is not `1`, or `any=1` comes without `where=send`; your `v` is outside ODMain's `vmin`–`v`; `app` reads as ODMain; ODMain cannot draw `symbol`; or you are over 4 providers, 4 topics, 8 offers or the rate |
| Your row is missing on an item | Without `any=1`, the item's identity is not in `ids`; `roles` leaves out this device; the item is the user's own marker, a TAK contact or a machine's track, or has an invalid uid; or ODMain has the screen: placing a mark, drawing a line or an area, setting a firing area, or showing one of its sheets                                                |
| Your row goes away             | ODMain restarted (re-offer on its DISCOVER), or you missed `open` three times in a row (offer again)                                                                                                                                                                                                                                                        |
| A changed label does not show  | `label`, `label_fi` and `symbol` hold until you WITHDRAW. Withdraw, then offer                                                                                                                                                                                                                                                                              |
