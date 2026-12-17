package fi.opendefence.atak.main.core.item

/**
 * Whether [uid], an item's author or a change's creator as its sender claims, is this device, whose own uid is [device]:
 * true only when both are given, [device] is a uid and they are equal. A device unknown or not a uid, or a claim not
 * given, is never this device. The claim is the sender's word.
 */
fun isThisDevice(
    uid: String?,
    device: String?,
): Boolean = uid != null && device != null && isUid(device) && uid == device
