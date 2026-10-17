package fi.opendefence.atak.main.core.orbat

import kotlin.test.assertIs

/** The ORBAT an edit gave; fails the test when it was refused. */
internal fun Edit.ok(): Orbat = assertIs<Edit.Ok>(this, toString()).orbat

internal fun refused(reason: Edit.Reason) = Edit.Refused(reason)
