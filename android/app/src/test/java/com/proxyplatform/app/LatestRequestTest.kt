package com.proxyplatform.app

import org.junit.Assert.*
import org.junit.Test

class LatestRequestTest {
    @Test fun oldCatalogOrQuoteCannotReplaceTheNewSelection() {
        val requests = LatestRequest()
        val old = requests.next()
        val current = requests.next()
        assertFalse(requests.isCurrent(old))
        assertTrue(requests.isCurrent(current))
    }

    @Test fun dismissOrStopInvalidatesAnInFlightResult() {
        val requests = LatestRequest()
        val startup = requests.next()
        requests.next()
        assertFalse(requests.isCurrent(startup))
    }

    @Test fun independentResourcesDoNotInvalidateEachOther() {
        val catalogs = LatestRequest()
        val quotes = LatestRequest()
        val catalog = catalogs.next()
        quotes.next(); quotes.next()
        assertTrue(catalogs.isCurrent(catalog))
    }
}
