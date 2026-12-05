package com.meow.straynet.mesh

/**
 * Notification-worthy events the mesh controller decodes, routed through
 * [com.meow.straynet.data.repository.NotificationMode] filtering (spec section 7.1) before
 * the foreground service turns them into an actual system notification.
 */
enum class IncomingAlertKind { FAMILY_STATUS, FAMILY_CRITICAL, OFFICIAL, TEXT_MESSAGE, POINT_OR_HAZARD }

data class IncomingAlertEvent(val kind: IncomingAlertKind, val title: String, val body: String)
