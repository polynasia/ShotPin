package com.polynasia.shotpin.ui.map

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * "Show this spot on the map" requests from other screens (the spot list). App-wide and
 * conflated: the map is below the list on the back stack and picks the latest request up.
 */
class MapFocus {
    private val requests = Channel<Long>(Channel.CONFLATED)
    val spotIds: Flow<Long> = requests.receiveAsFlow()

    fun show(spotId: Long) {
        requests.trySend(spotId)
    }
}
