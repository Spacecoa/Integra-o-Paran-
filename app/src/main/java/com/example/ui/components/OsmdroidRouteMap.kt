package com.example.ui.components

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.offline.OfflineMapTileEngine
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.*
import org.osmdroid.config.Configuration
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import kotlin.math.roundToInt

@Composable
fun OsmdroidRouteMap(
    tileEngine: OfflineMapTileEngine,
    routePlan: OptimizedRoutePlan,
    activeOrders: List<DeliveryOrder>,
    telemetry: LiveTelemetryState,
    couriers: List<Courier>,
    activeCourierId: String,
    activeVehicleType: VehicleType,
    offlineModeEnabled: Boolean,
    centerTrigger: Int,
    modifier: Modifier = Modifier,
    onMapViewReady: (MapView) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = "RotaGridAndroid/2.0"
        }
        MapView(context).apply {
            setTileProvider(tileEngine.createOsmdroidTileProvider())
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 10.5
            maxZoomLevel = 18.0
            controller.setZoom(13.2)
            controller.setCenter(GeoPoint(telemetry.lat, telemetry.lon))
        }
    }

    val hubDrawable = remember(context) { createSmallHubDrawable(context) }
    val secondaryCourierDrawable = remember(context) { createSecondaryCourierDrawable(context) }
    val stopIconCache = remember(context) { mutableMapOf<String, BitmapDrawable>() }
    val startIconCache = remember(context) { mutableMapOf<Boolean, BitmapDrawable>() }
    val destIconCache = remember(context) { mutableMapOf<Boolean, BitmapDrawable>() }
    val vehicleIconCache = remember(context) { mutableMapOf<String, BitmapDrawable>() }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onMapViewReady(mapView)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    LaunchedEffect(centerTrigger) {
        if (centerTrigger > 0) {
            mapView.controller.animateTo(GeoPoint(telemetry.lat, telemetry.lon), 13.8, 500L)
        }
    }

    LaunchedEffect(offlineModeEnabled, tileEngine.useDarkCartography) {
        mapView.setUseDataConnection(!offlineModeEnabled)
        mapView.tileProvider.clearTileCache()
        mapView.invalidate()
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            view.overlays.clear()

            // 1. Render subtle offline road-graph hub corridor dots
            for (node in OfflineRoadRouter.nodes) {
                val hubMarker = Marker(view).apply {
                    position = GeoPoint(node.lat, node.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = node.name
                    snippet = "Nó Offline A* (${node.regionId})"
                    icon = hubDrawable
                }
                view.overlays.add(hubMarker)
            }

            // Identify current delivery start point and final destination
            val currentDeliveryOrder = activeOrders.find {
                it.id == routePlan.stops.firstOrNull()?.orderId
            } ?: activeOrders.firstOrNull()

            val startMatchingStop = currentDeliveryOrder?.let { order ->
                routePlan.stops.firstOrNull {
                    it.orderId == order.id && it.stopType == StopType.COLETA
                }
            }
            val finalDestinationStop = routePlan.stops.lastOrNull()

            // 2a. If pickup already completed, draw subtle completed leg from start point to vehicle
            if (currentDeliveryOrder != null && currentDeliveryOrder.pickupCompleted) {
                val completedLeg = Polyline(view).apply {
                    setPoints(
                        listOf(
                            GeoPoint(currentDeliveryOrder.pickupLat, currentDeliveryOrder.pickupLon),
                            GeoPoint(telemetry.lat, telemetry.lon)
                        )
                    )
                    outlinePaint.apply {
                        color = Color.argb(135, 5, 148, 79)
                        strokeWidth = 7f
                        strokeCap = Paint.Cap.ROUND
                        pathEffect = DashPathEffect(floatArrayOf(16f, 12f), 0f)
                        isAntiAlias = true
                    }
                    title = "Trecho inicial concluído"
                    snippet = "Partida: ${currentDeliveryOrder.pickupLabel}"
                }
                view.overlays.add(completedLeg)
            }

            // 2b. Render active route segments with clean Uber/99-inspired contrast
            for (segment in routePlan.segments) {
                if (segment.polyline.size >= 2) {
                    val line = Polyline(view).apply {
                        setPoints(segment.polyline.map { GeoPoint(it.lat, it.lon) })
                        outlinePaint.apply {
                            color = if (segment.isOfflineVerified) {
                                Color.parseColor("#276EF1")
                            } else {
                                Color.parseColor("#D97706")
                            }
                            strokeWidth = 10f
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                            isAntiAlias = true
                        }
                        title = segment.roadSummary
                        snippet = "${"%.1f".format(segment.distanceKm)} km • ${segment.durationMin} min"
                    }
                    view.overlays.add(line)
                }
            }

            // 3. Render intermediate numbered stop markers (Coleta / Entrega),
            // leaving start point and final destination to their dedicated custom markers
            routePlan.stops.forEach { stop ->
                val isStartStop = startMatchingStop?.id == stop.id
                val isFinalStop = finalDestinationStop?.id == stop.id
                if (!isStartStop && !isFinalStop) {
                    val marker = Marker(view).apply {
                        position = GeoPoint(stop.lat, stop.lon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        title = "#${stop.sequenceIndex} ${stop.stopType.displayName} • ${stop.orderCode}"
                        snippet = "${stop.addressLabel} (${stop.etaMinutes} min)"
                        val pinKey = "${stop.sequenceIndex}_${stop.stopType == StopType.COLETA}_${stop.urgency == OrderUrgency.CRITICO}"
                        icon = stopIconCache.getOrPut(pinKey) {
                            createStopPinDrawable(
                                context = context,
                                sequence = stop.sequenceIndex,
                                isPickup = stop.stopType == StopType.COLETA,
                                isUrgent = stop.urgency == OrderUrgency.CRITICO
                            )
                        }
                    }
                    view.overlays.add(marker)
                }
            }

            // 4. Render secondary couriers in fleet
            couriers.filter { it.id != activeCourierId }.forEach { other ->
                val marker = Marker(view).apply {
                    position = GeoPoint(other.currentLat, other.currentLon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    title = "${other.name} (${other.vehicleType.displayName})"
                    snippet = other.plateOrCode
                    icon = secondaryCourierDrawable
                }
                view.overlays.add(marker)
            }

            // 5. Render custom Current Delivery Start Point marker ("PARTIDA")
            if (currentDeliveryOrder != null) {
                val startMarker = Marker(view).apply {
                    position = GeoPoint(currentDeliveryOrder.pickupLat, currentDeliveryOrder.pickupLon)
                    setAnchor(Marker.ANCHOR_CENTER, 110f / 124f)
                    title = "Partida • ${currentDeliveryOrder.orderCodeSafe()}"
                    snippet = if (currentDeliveryOrder.pickupCompleted) {
                        "Coleta realizada • ${currentDeliveryOrder.pickupLabel}"
                    } else {
                        "Início da entrega • ${currentDeliveryOrder.pickupLabel}"
                    }
                    icon = startIconCache.getOrPut(currentDeliveryOrder.pickupCompleted) {
                        createDeliveryStartMarkerDrawable(
                            context = context,
                            isPickupCompleted = currentDeliveryOrder.pickupCompleted
                        )
                    }
                }
                view.overlays.add(startMarker)
            }

            // 6. Render custom Final Destination marker ("DESTINO")
            if (finalDestinationStop != null) {
                val isUrgentDest = finalDestinationStop.urgency == OrderUrgency.CRITICO
                val finalMarker = Marker(view).apply {
                    position = GeoPoint(finalDestinationStop.lat, finalDestinationStop.lon)
                    setAnchor(Marker.ANCHOR_CENTER, 110f / 124f)
                    title = "Destino Final • ${finalDestinationStop.orderCode}"
                    snippet = "${finalDestinationStop.addressLabel} • ETA ${finalDestinationStop.etaMinutes} min"
                    icon = destIconCache.getOrPut(isUrgentDest) {
                        createFinalDestinationMarkerDrawable(
                            context = context,
                            isUrgent = isUrgentDest
                        )
                    }
                }
                view.overlays.add(finalMarker)
            }

            // 7. Render active Current Vehicle Location marker on top with heading cone & silhouette
            val quantizedBearing = ((((telemetry.bearingDeg % 360.0) + 360.0) % 360.0) / 5.0).roundToInt() * 5
            val vehicleKey = "${activeVehicleType.name}_${quantizedBearing}_${telemetry.isOffRoute}"
            val vehicleMarker = Marker(view).apply {
                position = GeoPoint(telemetry.lat, telemetry.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                title = if (telemetry.isRealGps) {
                    "Veículo Atual (GPS)"
                } else {
                    "Veículo Atual (${activeVehicleType.displayName})"
                }
                snippet = "${telemetry.speedKmh.roundToInt()} km/h • Próx: ${telemetry.etaToNextStopMin} min"
                icon = vehicleIconCache.getOrPut(vehicleKey) {
                    if (vehicleIconCache.size > 160) vehicleIconCache.clear()
                    createVehicleLocationDrawable(
                        context = context,
                        vehicleType = activeVehicleType,
                        bearingDeg = quantizedBearing.toFloat(),
                        isOffRoute = telemetry.isOffRoute
                    )
                }
            }
            view.overlays.add(vehicleMarker)

            view.invalidate()
        }
    )
}

private fun DeliveryOrder.orderCodeSafe(): String = code.ifBlank { id }

private fun createSmallHubDrawable(context: Context): BitmapDrawable {
    val size = 14
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(58, 107, 114, 128)
    }
    c.drawCircle(size / 2f, size / 2f, 2.4f, p)
    return BitmapDrawable(context.resources, bmp)
}

private fun createSecondaryCourierDrawable(context: Context): BitmapDrawable {
    val size = 24
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(225, 255, 255, 255) }
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 107, 114, 128)
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    c.drawCircle(size / 2f, size / 2f, 8f, bg)
    c.drawCircle(size / 2f, size / 2f, 8f, ring)
    return BitmapDrawable(context.resources, bmp)
}

private fun createStopPinDrawable(
    context: Context,
    sequence: Int,
    isPickup: Boolean,
    isUrgent: Boolean
): BitmapDrawable {
    val w = 72
    val h = 86
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)

    val fillColor = when {
        isUrgent -> Color.parseColor("#E11900")
        isPickup -> Color.parseColor("#05944F")
        else -> Color.parseColor("#111315")
    }

    val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 0, 0, 0)
    }
    c.drawCircle(w / 2f, h - 8f, 9f, shadow)

    val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    val path = Path().apply {
        moveTo(w / 2f, h - 8f)
        lineTo(w / 2f - 13f, 44f)
        lineTo(w / 2f + 13f, 44f)
        close()
    }
    c.drawPath(path, pinPaint)
    c.drawCircle(w / 2f, 30f, 21f, pinPaint)
    c.drawCircle(w / 2f, 30f, 21f, borderPaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 21f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val label = "$sequence${if (isPickup) "C" else "E"}"
    val textY = 30f - ((textPaint.descent() + textPaint.ascent()) / 2f)
    c.drawText(label, w / 2f, textY, textPaint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createDeliveryStartMarkerDrawable(
    context: Context,
    isPickupCompleted: Boolean
): BitmapDrawable {
    val w = 156
    val h = 124
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = w / 2f
    val anchorY = h - 14f

    val accent = if (isPickupCompleted) Color.parseColor("#0F766E") else Color.parseColor("#05944F")

    // Ground bullseye ring at exact start coordinate
    val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 5, 148, 79)
    }
    c.drawCircle(cx, anchorY, 15f, auraPaint)

    val groundDotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    val groundDotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    c.drawCircle(cx, anchorY, 6f, groundDotFill)
    c.drawCircle(cx, anchorY, 6f, groundDotStroke)

    // Pin stem + circular head
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    val stem = Path().apply {
        moveTo(cx, anchorY - 4f)
        lineTo(cx - 12f, 76f)
        lineTo(cx + 12f, 76f)
        close()
    }
    c.drawPath(stem, fillPaint)
    c.drawCircle(cx, 62f, 21f, fillPaint)
    c.drawCircle(cx, 62f, 21f, borderPaint)

    // Origin concentric ring glyph inside pin head
    val innerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
    }
    val innerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    c.drawCircle(cx, 62f, 10f, innerRing)
    c.drawCircle(cx, 62f, 4.2f, innerDot)

    // Crisp "PARTIDA" pill tag above pin
    val pillRect = RectF(cx - 52f, 6f, cx + 52f, 32f)
    c.drawRoundRect(pillRect, 13f, 13f, fillPaint)
    val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    c.drawRoundRect(pillRect, 13f, 13f, pillBorder)

    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.06f
    }
    val labelY = pillRect.centerY() - ((labelPaint.descent() + labelPaint.ascent()) / 2f)
    c.drawText("PARTIDA", cx, labelY, labelPaint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createFinalDestinationMarkerDrawable(
    context: Context,
    isUrgent: Boolean
): BitmapDrawable {
    val w = 156
    val h = 124
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = w / 2f
    val anchorY = h - 14f

    val fillColor = if (isUrgent) Color.parseColor("#B91C1C") else Color.parseColor("#111315")

    // Ground destination target halo
    val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isUrgent) Color.argb(60, 225, 25, 0) else Color.argb(50, 17, 19, 21)
    }
    c.drawCircle(cx, anchorY, 15f, auraPaint)

    val groundSquare = RectF(cx - 5.5f, anchorY - 5.5f, cx + 5.5f, anchorY + 5.5f)
    val groundFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    val groundStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
    }
    c.drawRect(groundSquare, groundFill)
    c.drawRect(groundSquare, groundStroke)

    // Pin stem + Uber-style destination squircle head
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    val stem = Path().apply {
        moveTo(cx, anchorY - 4f)
        lineTo(cx - 12f, 77f)
        lineTo(cx + 12f, 77f)
        close()
    }
    c.drawPath(stem, fillPaint)

    val headRect = RectF(cx - 21f, 41f, cx + 21f, 83f)
    c.drawRoundRect(headRect, 11f, 11f, fillPaint)
    c.drawRoundRect(headRect, 11f, 11f, borderPaint)

    // Checkered 3x2 arrival flag grid inside the destination head
    val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val subtlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(95, 255, 255, 255) }
    val cellSize = 6.5f
    val startX = cx - (cellSize * 1.5f)
    val startY = 62f - cellSize
    for (row in 0 until 2) {
        for (col in 0 until 3) {
            val rect = RectF(
                startX + col * cellSize,
                startY + row * cellSize,
                startX + (col + 1) * cellSize,
                startY + (row + 1) * cellSize
            )
            c.drawRect(rect, if ((row + col) % 2 == 0) whitePaint else subtlePaint)
        }
    }

    // Crisp "DESTINO" pill tag above pin
    val pillRect = RectF(cx - 53f, 6f, cx + 53f, 32f)
    c.drawRoundRect(pillRect, 13f, 13f, fillPaint)
    val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    c.drawRoundRect(pillRect, 13f, 13f, pillBorder)

    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.06f
    }
    val labelY = pillRect.centerY() - ((labelPaint.descent() + labelPaint.ascent()) / 2f)
    c.drawText("DESTINO", cx, labelY, labelPaint)

    return BitmapDrawable(context.resources, bmp)
}

private fun createVehicleLocationDrawable(
    context: Context,
    vehicleType: VehicleType,
    bearingDeg: Float,
    isOffRoute: Boolean
): BitmapDrawable {
    val size = 112
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f

    val accent = if (isOffRoute) Color.parseColor("#E11900") else Color.parseColor("#276EF1")
    val haloFill = if (isOffRoute) Color.argb(46, 225, 25, 0) else Color.argb(46, 39, 110, 241)
    val haloStroke = if (isOffRoute) Color.argb(120, 225, 25, 0) else Color.argb(110, 39, 110, 241)

    // Outer live GPS tracking halo
    c.drawCircle(cx, cy, 45f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = haloFill })
    c.drawCircle(
        cx,
        cy,
        45f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = haloStroke
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
    )

    c.save()
    c.rotate(bearingDeg, cx, cy)

    // Directional forward heading cone
    val conePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isOffRoute) Color.argb(115, 225, 25, 0) else Color.argb(115, 39, 110, 241)
    }
    val cone = Path().apply {
        moveTo(cx, cy - 45f)
        lineTo(cx + 15f, cy - 16f)
        lineTo(cx - 15f, cy - 16f)
        close()
    }
    c.drawPath(cone, conePaint)

    // Elevated circular puck shadow + border + accent core
    c.drawCircle(cx, cy + 2f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(75, 0, 0, 0) })
    c.drawCircle(cx, cy, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    c.drawCircle(cx, cy, 19.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })

    // Crisp top-down vehicle silhouette facing forward (upward before rotation)
    val vehiclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val windshieldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }

    when (vehicleType) {
        VehicleType.MOTO_EXPRESS, VehicleType.CARGO_BIKE -> {
            // Streamlined top-down moto/bike body + handlebars + forward arrow nose
            val body = RectF(cx - 4.5f, cy - 12f, cx + 4.5f, cy + 12f)
            c.drawRoundRect(body, 4.5f, 4.5f, vehiclePaint)
            // Handlebars / front shield
            val bars = RectF(cx - 10f, cy - 6.5f, cx + 10f, cy - 3f)
            c.drawRoundRect(bars, 2f, 2f, vehiclePaint)
            // Delivery box on back
            val cargoBox = RectF(cx - 6f, cy + 2f, cx + 6f, cy + 11f)
            c.drawRoundRect(cargoBox, 2.5f, 2.5f, vehiclePaint)
            c.drawRect(RectF(cx - 3.5f, cy + 4.2f, cx + 3.5f, cy + 8.8f), windshieldPaint)
        }
        VehicleType.FIORINO_VAN, VehicleType.VAN_REFRIGERADA -> {
            // Top-down commercial van / utility body with windshield & cab
            val vanBody = RectF(cx - 8f, cy - 12.5f, cx + 8f, cy + 12.5f)
            c.drawRoundRect(vanBody, 4.5f, 4.5f, vehiclePaint)
            // Side mirrors
            c.drawRoundRect(RectF(cx - 10.5f, cy - 6.5f, cx - 7.5f, cy - 3.5f), 1.5f, 1.5f, vehiclePaint)
            c.drawRoundRect(RectF(cx + 7.5f, cy - 6.5f, cx + 10.5f, cy - 3.5f), 1.5f, 1.5f, vehiclePaint)
            // Front windshield cutout
            val windshield = Path().apply {
                moveTo(cx - 6f, cy - 8f)
                lineTo(cx + 6f, cy - 8f)
                lineTo(cx + 4.8f, cy - 3f)
                lineTo(cx - 4.8f, cy - 3f)
                close()
            }
            c.drawPath(windshield, windshieldPaint)
        }
    }

    c.restore()

    return BitmapDrawable(context.resources, bmp)
}
