package com.abhiproooo.cosmos.app

import com.abhiproooo.cosmos.core.Vec2

/**
 * 2D camera over the canvas.
 *
 * [offsetX]/[offsetY] is the world point shown at the top-left screen corner.
 * Zoom is a plain scale factor, so world units are screen pixels at zoom 1.
 */
class Camera {

    var zoom = 1f
        private set

    var offsetX = 0f
        private set

    var offsetY = 0f
        private set

    fun screenToWorld(screenX: Float, screenY: Float): Vec2 =
        Vec2(offsetX + screenX / zoom, offsetY + screenY / zoom)

    /** Converts a world point back to screen coordinates. */
    fun worldToScreen(world: Vec2): Vec2 =
        Vec2((world.x - offsetX) * zoom, (world.y - offsetY) * zoom)

    /** Pan by a screen-space delta. */
    fun panBy(dxScreen: Float, dyScreen: Float) {
        offsetX -= dxScreen / zoom
        offsetY -= dyScreen / zoom
    }

    /** Zoom around a screen-space focal point so the world point stays put. */
    fun zoomBy(factor: Float, focalX: Float, focalY: Float) {
        val worldX = offsetX + focalX / zoom
        val worldY = offsetY + focalY / zoom
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        offsetX = worldX - focalX / zoom
        offsetY = worldY - focalY / zoom
    }

    fun setView(newZoom: Float, newOffsetX: Float, newOffsetY: Float) {
        zoom = newZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        offsetX = newOffsetX
        offsetY = newOffsetY
    }

    fun reset() {
        zoom = 1f
        offsetX = 0f
        offsetY = 0f
    }

    private companion object {
        const val MIN_ZOOM = 0.1f
        const val MAX_ZOOM = 24f
    }
}
