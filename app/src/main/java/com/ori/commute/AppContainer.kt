package com.ori.commute

import android.content.Context
import com.ori.commute.planner.Planner
import com.ori.commute.planner.RoutesGateway
import java.time.Clock
import java.time.ZoneId

/**
 * Manual dependency container (no Hilt). One instance per process, owned by [CommuteApp].
 * Later phases add RoutesClient, repositories, SnapshotStore and RequestBudget here.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val zone: ZoneId = ZoneId.of("Asia/Jerusalem")
    val clock: Clock = Clock.system(zone)

    /** True when a real key was supplied in local.properties. */
    val hasApiKey: Boolean = BuildConfig.MAPS_API_KEY.isNotBlank() &&
        BuildConfig.MAPS_API_KEY != "DEFAULT_API_KEY"

    /** Set in Phase 3 once RoutesClient exists. */
    var routesGateway: RoutesGateway? = null

    fun planner(gateway: RoutesGateway): Planner = Planner(gateway, zone)
}
