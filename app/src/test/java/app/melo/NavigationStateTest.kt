package app.melo

import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Test

class NavigationStateTest {
    @Test fun differentArtistsAndCollectionsKeepTheirOwnRouteIdentity() {
        val nav = MeloNavigator()
        nav.push(MeloDestination.COLLECTION, "collection:first")
        nav.push(MeloDestination.ARTIST, "artist:first")
        nav.push(MeloDestination.COLLECTION, "collection:second")
        assertEquals("collection:second", nav.pageRoute.origin)
        nav.pop(); assertEquals("artist:first", nav.pageRoute.origin)
        nav.pop(); assertEquals("collection:first", nav.pageRoute.origin)
    }
    @Test fun detailRoutesPopToTheirActualOrigin() {
        val nav = MeloNavigator()
        nav.push(MeloDestination.COLLECTION, "mix:DAILY")
        nav.push(MeloDestination.ARTIST, "artist:specimen")
        nav.push(MeloDestination.SETTINGS)
        nav.pop(); assertEquals(MeloDestination.ARTIST, nav.current)
        nav.pop(); assertEquals(MeloDestination.COLLECTION, nav.current)
        assertEquals("artist:specimen", nav.sharedKey)
        nav.pop(); assertEquals(MeloDestination.LISTEN, nav.current)
    }
    @Test fun playerModesAndToolsHavePredictableBackBehaviour() {
        val nav = MeloNavigator(); nav.select(2)
        nav.push(MeloDestination.PLAYER); assertTrue(nav.playerVisible)
        nav.push(MeloDestination.LYRICS); nav.pop(); assertEquals(MeloDestination.PLAYER, nav.current)
        nav.push(MeloDestination.AUDIO); assertFalse(nav.playerVisible)
        nav.pop(); assertTrue(nav.playerVisible)
        nav.push(MeloDestination.QUEUE); assertTrue(nav.playerVisible)
        nav.pop(); nav.closePlayer(); assertEquals(MeloDestination.LIBRARY, nav.current)
    }
    @Test fun selectingAMainDestinationClearsDetailHistory() {
        val nav = MeloNavigator(); nav.push(MeloDestination.DOWNLOADS); nav.select(1)
        assertFalse(nav.canPop); assertEquals(MeloDestination.SEARCH, nav.current)
        nav.pop(); assertEquals(MeloDestination.LISTEN, nav.current)
    }
}
