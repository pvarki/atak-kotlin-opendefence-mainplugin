package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.inbox.Author.How
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuthorTest {
    private val alfa = "ANDROID-alfa"
    private val hq = "ANDROID-hq"
    private val cp = "ANDROID-cp"
    private val contacts = mapOf(alfa to "ALFA-2", hq to "HQ", cp to "CP-1")
    private val point = AuthorFacts(point = true)

    private fun of(f: AuthorFacts) = Author.of(f)

    @Test
    fun `my own mark is mine whatever it carries, and this device as its parent is only named`() {
        assertEquals(Author(How.YOU), of(point.copy(mine = true, owner = "ALFA-2", parentUid = alfa, contacts = contacts)))
        val me = "ANDROID-me"
        assertEquals(
            Author(How.BY, Who("DELTA-4")),
            of(point.copy(parentUid = me, contacts = contacts + (me to "DELTA-4"))),
            "not in MyMarks: never you, but this device's callsign",
        )
    }

    @Test
    fun `the owner comes first, and the card names a sender who is someone else`() {
        assertEquals(
            Author(How.BY, Who("ALFA-2"), sentBy = Who("HQ")),
            of(point.copy(owner = "ALFA-2", parentUid = hq, contacts = contacts)),
            "HQ drew it on ALFA-2's behalf",
        )
        assertEquals(Author(How.BY, Who("ALFA-2")), of(point.copy(owner = "ALFA-2", parentUid = alfa, contacts = contacts)))
        assertEquals(Author(How.BY, Who("ALFA-2")), of(point.copy(owner = "ALFA-2", parentUid = "ANDROID-x")), "no name to say")
        assertEquals(
            Author(How.BY, Who("ALFA-2"), addedBy = Who("HQ")),
            of(point.copy(owner = "ALFA-2", fromFeed = true, firstAdder = hq, parentUid = alfa, contacts = contacts)),
            "an owner holds through feeds",
        )
    }

    @Test
    fun `an owner longer than a label, with a bar or that NetText refuses counts as none`() {
        val parent = point.copy(parentUid = alfa, contacts = contacts)
        listOf("x".repeat(25), "A|B", "ALFA 2").forEach {
            assertEquals(Author(How.BY, Who("ALFA-2")), of(parent.copy(owner = it)), it)
        }
    }

    @Test
    fun `a line, an area or a route is by its parent, a feed or not`() {
        val shape = AuthorFacts(point = false, parentUid = alfa, parentCallsign = "OLD-NAME", contacts = contacts)
        assertEquals(Author(How.BY, Who("ALFA-2")), of(shape), "the live contact name over parent_callsign")
        assertEquals(
            Author(How.BY, Who("ALFA-2"), addedBy = Who("HQ")),
            of(shape.copy(fromFeed = true, firstAdder = hq)),
            "Data Sync leaves it",
        )
        assertEquals(Author(How.BY, Who("OLD-NAME")), of(shape.copy(contacts = emptyMap())), "no contact: its callsign")
        assertEquals(Author(How.BY, Who(null)), of(shape.copy(parentCallsign = null, contacts = emptyMap())), "unknown")
    }

    @Test
    fun `a point not from a feed is by its parent`() {
        assertEquals(Author(How.BY, Who("BRAVO-1")), of(point.copy(parentUid = "ANDROID-b", parentCallsign = "BRAVO-1")))
        assertEquals(Author(How.NONE), of(point.copy(parentCallsign = "BRAVO-1")), "a callsign without a uid says nothing")
        assertEquals(Author(How.NONE), of(point))
    }

    @Test
    fun `a feed point is by its first adder, and the card names a later changer`() {
        val feed = point.copy(fromFeed = true, firstAdder = alfa, parentUid = hq, parentCallsign = "HQ-OLD", contacts = contacts)
        assertEquals(Author(How.BY, Who("ALFA-2"), changedBy = Who("HQ")), of(feed), "HQ published it last")
        assertEquals(Author(How.BY, Who("ALFA-2"), changedBy = Who("CP-1")), of(feed.copy(lastChanger = cp)), "the latest notice")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(parentUid = alfa)), "never changed by another")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(lastChanger = alfa)), "its adder changed it last")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(parentUid = null)))
        assertEquals(
            Author(How.BY, Who("ALFA-2"), changedBy = Who(null)),
            of(feed.copy(lastChanger = "ANDROID-stranger")),
            "a changer with no contact and not the parent is unknown",
        )
    }

    @Test
    fun `a first adder with no contact is named by parent_callsign only when it is the parent`() {
        val feed = point.copy(fromFeed = true, firstAdder = "ANDROID-a", parentUid = "ANDROID-a", parentCallsign = "ALFA-2")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed))
        assertEquals(
            Author(How.BY, Who(null), changedBy = Who("BRAVO-1")),
            of(feed.copy(parentUid = "ANDROID-b", parentCallsign = "BRAVO-1")),
            "never another device's callsign",
        )
    }

    @Test
    fun `the card names who first added it to its feed, unless it is by them or they sent it`() {
        val feed = AuthorFacts(point = false, fromFeed = true, firstAdder = cp, parentUid = alfa, contacts = contacts)
        assertEquals(Author(How.BY, Who("ALFA-2"), addedBy = Who("CP-1")), of(feed))
        assertEquals(Author(How.NONE, addedBy = Who("CP-1")), of(feed.copy(parentUid = null)), "no author, but its adder")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(firstAdder = alfa)), "its author added it")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(fromFeed = false)), "not from a feed")
        assertEquals(Author(How.YOU), of(feed.copy(mine = true)))
        assertEquals(Author(How.BY, Who("ALFA-2")), of(feed.copy(firstAdder = "ANDROID-stranger")), "an adder with no name")
        val owned = point.copy(owner = "ALFA-2", fromFeed = true, firstAdder = hq, parentUid = hq, contacts = contacts)
        assertEquals(Author(How.BY, Who("ALFA-2"), sentBy = Who("HQ")), of(owned), "HQ sent and added it: named once")
    }

    @Test
    fun `a feed point with no first add known is published by its parent`() {
        val feed = point.copy(fromFeed = true, parentUid = hq, contacts = contacts)
        assertEquals(Author(How.PUBLISHED_BY, Who("HQ")), of(feed))
        assertEquals(Author(How.PUBLISHED_BY, Who("HQ")), of(feed.copy(firstAdder = "not a uid!")), "a bad uid counts as none")
        assertEquals(Author(How.NONE), of(feed.copy(parentUid = null)))
    }

    @Test
    fun `never a raw uid, and every name passes NetText`() {
        assertEquals(Author(How.NONE), of(point.copy(parentUid = "bad uid", parentCallsign = "ALFA-2")), "a bad uid counts as none")
        val refused = mapOf(alfa to "ALFA 2")
        assertEquals(Author(How.BY, Who("ALFA-2")), of(point.copy(parentUid = alfa, parentCallsign = "ALFA-2", contacts = refused)))
        assertEquals(Author(How.BY, Who(null)), of(point.copy(parentUid = alfa, parentCallsign = "ㅤ", contacts = refused)))
        assertEquals(Author(How.BY, Who(null)), of(point.copy(parentUid = alfa, parentCallsign = "x".repeat(Author.MAX_NAME + 1))))
        val longest = "x".repeat(Author.MAX_NAME)
        assertEquals(Author(How.BY, Who(longest)), of(point.copy(parentUid = alfa, parentCallsign = longest)))
    }

    @Test
    fun `a map label names only a plain by, never you or the last publisher`() {
        assertEquals("ALFA-2", Author(How.BY, Who("ALFA-2"), sentBy = Who("HQ")).byName)
        assertNull(Author(How.BY, Who(null)).byName, "unknown")
        assertNull(Author(How.PUBLISHED_BY, Who("HQ")).byName, "Data Sync rewrites it at every publish")
        assertNull(Author(How.YOU).byName)
        assertNull(Author(How.NONE).byName)
    }

    @Test
    fun `who first added a feed item is named as the author is, never for mine or off a feed`() {
        val feed = point.copy(fromFeed = true, firstAdder = cp, owner = "ALFA-2", contacts = contacts)
        assertEquals("CP-1", Author.adder(feed))
        assertEquals("CP-1", Author.adder(feed.copy(point = false, owner = null, parentUid = alfa)), "a line, by its parent")
        assertEquals(
            "ALFA-2",
            Author.adder(feed.copy(firstAdder = "ANDROID-a", parentUid = "ANDROID-a", parentCallsign = "ALFA-2")),
            "its parent's callsign, only when it is the parent",
        )
        assertNull(Author.adder(feed.copy(firstAdder = "ANDROID-x", parentCallsign = "HQ")), "no contact: unknown, never the uid")
        assertNull(Author.adder(feed.copy(contacts = mapOf(cp to "CP 1"))), "NetText refuses the name")
        assertNull(Author.adder(feed.copy(firstAdder = "bad uid")), "a bad uid counts as none")
        assertNull(Author.adder(feed.copy(firstAdder = null)))
        assertNull(Author.adder(feed.copy(mine = true)), "mine")
        assertNull(Author.adder(feed.copy(fromFeed = false)), "not from a feed")
    }

    @Test
    fun `a copy's sender is its parent, named as the author is, whoever owns it`() {
        assertEquals("HQ", Author.sender(point.copy(owner = "ALFA-2", parentUid = hq, contacts = contacts)))
        assertEquals("ALFA-2", Author.sender(point.copy(owner = "ALFA-2", parentUid = alfa, contacts = contacts)), "the owner sent it")
        assertEquals("KILO-4", Author.sender(point.copy(owner = "ALFA-2", parentUid = "ANDROID-o", parentCallsign = "KILO-4")))
        assertNull(Author.sender(point.copy(owner = "ALFA-2", parentUid = "ANDROID-o")), "no name to say, and never the owner's")
        assertNull(Author.sender(point.copy(mine = true, parentUid = hq, contacts = contacts)), "mine")
        assertNull(Author.sender(point.copy(parentUid = "bad uid", parentCallsign = "HQ")), "a bad uid counts as none")
        assertNull(Author.sender(point.copy(parentCallsign = "HQ")))
    }
}
