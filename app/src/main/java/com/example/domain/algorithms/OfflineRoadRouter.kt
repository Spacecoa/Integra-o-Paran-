package com.example.domain.algorithms

import com.example.domain.model.LatLngPoint
import com.example.domain.model.RouteObjective
import com.example.domain.model.VehicleType
import java.util.PriorityQueue
import kotlin.math.roundToInt

/**
 * Offline Metropolitan Road-Graph Router using A* (A-Star) pathfinding.
 * Runs 100% locally with zero internet dependency, modeling arterial speeds,
 * congestion multipliers, and fuel/elevation weights across logistics corridors.
 */
object OfflineRoadRouter {

    data class RoadNode(
        val id: String,
        val name: String,
        val lat: Double,
        val lon: Double,
        val regionId: String
    )

    data class RoadEdge(
        val fromId: String,
        val toId: String,
        val roadName: String,
        val avgSpeedKmh: Double,
        val fuelPenalty: Double = 1.0
    )

    data class PathResult(
        val distanceKm: Double,
        val durationMin: Int,
        val roadSummary: String,
        val polyline: List<LatLngPoint>
    )

    val nodes: List<RoadNode> = listOf(
        RoadNode("se", "Praça da Sé / Centro", -23.5505, -46.6333, "centro_paulista"),
        RoadNode("republica", "República / Consolação", -23.5431, -46.6428, "centro_paulista"),
        RoadNode("paulista", "Av. Paulista / Trianon", -23.5614, -46.6559, "centro_paulista"),
        RoadNode("paraiso", "Paraíso / 23 de Maio", -23.5754, -46.6409, "centro_paulista"),
        RoadNode("barra_funda", "Terminal Barra Funda", -23.5255, -46.6675, "zona_oeste"),
        RoadNode("lapa", "Lapa / Marginal Tietê", -23.5208, -46.7024, "zona_oeste"),
        RoadNode("pinheiros", "Pinheiros / Faria Lima", -23.5673, -46.6938, "zona_oeste"),
        RoadNode("butanta", "Butantã / Raposo", -23.5718, -46.7082, "zona_oeste"),
        RoadNode("itaim", "Itaim Bibi / JK", -23.5865, -46.6788, "zona_sul"),
        RoadNode("vila_olimpia", "Vila Olímpia / Berrini", -23.5955, -46.6872, "zona_sul"),
        RoadNode("moema", "Moema / Ibirapuera", -23.6004, -46.6626, "zona_sul"),
        RoadNode("brooklin", "Brooklin / Marginal Pinheiros", -23.6114, -46.6974, "zona_sul"),
        RoadNode("santo_amaro", "Santo Amaro Hub", -23.6498, -46.7042, "zona_sul"),
        RoadNode("ipiranga", "Ipiranga / Av. do Estado", -23.5912, -46.6059, "abc_anchieta"),
        RoadNode("sacoma", "Sacomã / Via Anchieta", -23.6020, -46.6028, "abc_anchieta"),
        RoadNode("sao_bernardo", "São Bernardo Hub ABC", -23.6914, -46.5646, "abc_anchieta"),
        RoadNode("tatuape", "Tatuapé / Radial Leste", -23.5403, -46.5764, "leste_guarulhos"),
        RoadNode("penha", "Penha / Marginal Tietê Leste", -23.5236, -46.5446, "leste_guarulhos"),
        RoadNode("santana", "Santana / Z. Norte", -23.5019, -46.6251, "leste_guarulhos"),
        RoadNode("guarulhos_hub", "Hub Logístico Guarulhos", -23.4543, -46.5333, "leste_guarulhos")
    )

    private val nodeMap = nodes.associateBy { it.id }

    private val rawEdges: List<RoadEdge> = listOf(
        RoadEdge("se", "republica", "Av. Ipiranga / São Luís", 26.0, 1.15),
        RoadEdge("se", "paraiso", "Av. 23 de Maio Norte", 44.0, 1.0),
        RoadEdge("se", "ipiranga", "Av. do Estado", 40.0, 1.05),
        RoadEdge("se", "tatuape", "Radial Leste", 42.0, 1.05),
        RoadEdge("republica", "paulista", "Av. da Consolação", 28.0, 1.18),
        RoadEdge("republica", "barra_funda", "Elevado João Goulart", 46.0, 0.98),
        RoadEdge("republica", "santana", "Av. Tiradentes / Cruzeiro do Sul", 38.0, 1.08),
        RoadEdge("paulista", "paraiso", "Av. Paulista / Bernardino", 25.0, 1.15),
        RoadEdge("paulista", "pinheiros", "Av. Rebouças", 34.0, 1.10),
        RoadEdge("paulista", "itaim", "Av. 9 de Julho", 36.0, 1.08),
        RoadEdge("paraiso", "moema", "Av. 23 de Maio / Rubem Berta", 48.0, 0.95),
        RoadEdge("paraiso", "ipiranga", "Av. Ricardo Jafet", 45.0, 0.98),
        RoadEdge("barra_funda", "lapa", "Marginal Tietê Expressa", 62.0, 0.90),
        RoadEdge("barra_funda", "santana", "Marginal Tietê Central", 60.0, 0.90),
        RoadEdge("barra_funda", "pinheiros", "Av. Sumaré / Henrique Schaumann", 35.0, 1.12),
        RoadEdge("lapa", "butanta", "Marginal Pinheiros Norte", 58.0, 0.92),
        RoadEdge("lapa", "pinheiros", "Av. Queiroz Filho", 44.0, 1.0),
        RoadEdge("pinheiros", "butanta", "Av. Vital Brasil", 38.0, 1.05),
        RoadEdge("pinheiros", "itaim", "Av. Brigadeiro Faria Lima", 32.0, 1.12),
        RoadEdge("pinheiros", "vila_olimpia", "Marginal Pinheiros Expressa", 60.0, 0.90),
        RoadEdge("itaim", "vila_olimpia", "Av. Santo Amaro / Hélio Pellegrino", 34.0, 1.08),
        RoadEdge("itaim", "moema", "Av. República do Líbano", 36.0, 1.04),
        RoadEdge("vila_olimpia", "brooklin", "Av. Eng. Luís Carlos Berrini", 38.0, 1.02),
        RoadEdge("vila_olimpia", "moema", "Av. dos Bandeirantes", 42.0, 1.0),
        RoadEdge("moema", "brooklin", "Av. dos Bandeirantes / Roque Petroni", 40.0, 1.02),
        RoadEdge("moema", "sacoma", "Av. Jabaquara / Bandeirantes", 44.0, 0.98),
        RoadEdge("brooklin", "santo_amaro", "Marginal Pinheiros Sul", 56.0, 0.92),
        RoadEdge("santo_amaro", "sao_bernardo", "Corredor Diadema / Imigrantes", 52.0, 0.96),
        RoadEdge("ipiranga", "sacoma", "Av. das Juntas Provisórias", 46.0, 0.96),
        RoadEdge("ipiranga", "tatuape", "Av. Salim Farah Maluf", 52.0, 0.94),
        RoadEdge("sacoma", "sao_bernardo", "Rod. Anchieta", 68.0, 0.88),
        RoadEdge("tatuape", "penha", "Av. Radial Leste / Celso Garcia", 45.0, 1.0),
        RoadEdge("tatuape", "santana", "Marginal Tietê Leste", 58.0, 0.92),
        RoadEdge("penha", "guarulhos_hub", "Rod. Ayrton Senna / Dutra", 72.0, 0.86),
        RoadEdge("santana", "guarulhos_hub", "Rod. Fernão Dias / Dutra", 68.0, 0.88)
    )

    private val adjacency: Map<String, List<RoadEdge>> = buildMap<String, MutableList<RoadEdge>> {
        for (edge in rawEdges) {
            getOrPut(edge.fromId) { mutableListOf() }.add(edge)
            getOrPut(edge.toId) { mutableListOf() }.add(
                edge.copy(fromId = edge.toId, toId = edge.fromId)
            )
        }
    }

    fun nearestNode(lat: Double, lon: Double): RoadNode =
        nodes.minBy { GeoUtils.haversineKm(lat, lon, it.lat, it.lon) }

    /**
     * Runs A* pathfinding on the offline road graph between two arbitrary coordinates.
     */
    fun findRoute(
        from: LatLngPoint,
        to: LatLngPoint,
        objective: RouteObjective = RouteObjective.MAIS_RAPIDA,
        vehicleType: VehicleType = VehicleType.MOTO_EXPRESS
    ): PathResult {
        val directKm = GeoUtils.haversineKm(from, to)
        val startNode = nearestNode(from.lat, from.lon)
        val goalNode = nearestNode(to.lat, to.lon)

        if (directKm < 0.75 || startNode.id == goalNode.id) {
            val roadKm = (directKm * 1.18).coerceAtLeast(0.25)
            val speed = 34.0 * vehicleType.speedMultiplier
            val mins = ((roadKm / speed) * 60.0).roundToInt().coerceAtLeast(2)
            return PathResult(
                distanceKm = roadKm,
                durationMin = mins,
                roadSummary = "Acesso local via ${startNode.name}",
                polyline = listOf(from, to)
            )
        }

        val cameFrom = HashMap<String, Pair<String, RoadEdge>>()
        val gScore = HashMap<String, Double>().apply { put(startNode.id, 0.0) }
        val fScore = HashMap<String, Double>().apply {
            put(startNode.id, heuristic(startNode, goalNode, objective, vehicleType))
        }

        val openSet = PriorityQueue<Pair<String, Double>>(compareBy { it.second })
        openSet.add(startNode.id to fScore.getValue(startNode.id))
        val closed = HashSet<String>()

        while (openSet.isNotEmpty()) {
            val (currentId, _) = openSet.poll() ?: break
            if (currentId == goalNode.id) break
            if (!closed.add(currentId)) continue

            val currentNode = nodeMap.getValue(currentId)
            val edges = adjacency[currentId].orEmpty()
            for (edge in edges) {
                if (edge.toId in closed) continue
                val neighbor = nodeMap.getValue(edge.toId)
                val segKm = GeoUtils.haversineKm(
                    currentNode.lat, currentNode.lon,
                    neighbor.lat, neighbor.lon
                ) * 1.12

                val cost = edgeCost(segKm, edge, objective, vehicleType)
                val tentativeG = gScore.getValue(currentId) + cost
                if (tentativeG < gScore.getOrDefault(edge.toId, Double.MAX_VALUE)) {
                    cameFrom[edge.toId] = currentId to edge
                    gScore[edge.toId] = tentativeG
                    val f = tentativeG + heuristic(neighbor, goalNode, objective, vehicleType)
                    fScore[edge.toId] = f
                    openSet.add(edge.toId to f)
                }
            }
        }

        check(startNode.id == goalNode.id || goalNode.id in cameFrom) {
            "Destino inalcançável no grafo viário: ${startNode.id} -> ${goalNode.id}"
        }

        // Reconstruct path nodes and traversed edges
        val nodePath = mutableListOf<RoadNode>()
        val pathEdges = mutableListOf<RoadEdge>()
        var cursor: String? = goalNode.id
        while (cursor != null) {
            nodePath.add(nodeMap.getValue(cursor))
            val prev = cameFrom[cursor]
            if (prev != null) {
                pathEdges.add(prev.second)
                cursor = prev.first
            } else {
                cursor = null
            }
        }
        nodePath.reverse()
        pathEdges.reverse()

        val firstNodePt = LatLngPoint(nodePath.first().lat, nodePath.first().lon, nodePath.first().name)
        val lastNodePt = LatLngPoint(nodePath.last().lat, nodePath.last().lon, nodePath.last().name)
        val points = buildList {
            add(from)
            if (GeoUtils.haversineKm(from, firstNodePt) > 0.15) add(firstNodePt)
            for (i in 1 until nodePath.size - 1) {
                add(LatLngPoint(nodePath[i].lat, nodePath[i].lon, nodePath[i].name))
            }
            if (GeoUtils.haversineKm(lastNodePt, to) > 0.15) add(lastNodePt)
            add(to)
        }

        val accessSpeed = (34.0 * vehicleType.speedMultiplier).coerceAtLeast(10.0)
        var totalDistKm = 0.0
        var totalMinutes = 0.0

        val firstAccessKm = GeoUtils.haversineKm(from, firstNodePt)
        if (firstAccessKm > 0.15) {
            val accessRoadKm = firstAccessKm * 1.12
            totalDistKm += accessRoadKm
            totalMinutes += (accessRoadKm / accessSpeed) * 60.0
        }

        for (edge in pathEdges) {
            val u = nodeMap.getValue(edge.fromId)
            val v = nodeMap.getValue(edge.toId)
            val segKm = GeoUtils.haversineKm(u.lat, u.lon, v.lat, v.lon) * 1.12
            val segSpeed = (edge.avgSpeedKmh * vehicleType.speedMultiplier).coerceAtLeast(12.0)
            totalDistKm += segKm
            totalMinutes += (segKm / segSpeed) * 60.0
        }

        val lastAccessKm = GeoUtils.haversineKm(lastNodePt, to)
        if (lastAccessKm > 0.15) {
            val accessRoadKm = lastAccessKm * 1.12
            totalDistKm += accessRoadKm
            totalMinutes += (accessRoadKm / accessSpeed) * 60.0
        }

        if (totalDistKm <= 0.0) {
            for (i in 0 until points.size - 1) {
                totalDistKm += GeoUtils.haversineKm(points[i], points[i + 1]) * 1.08
            }
            totalMinutes = (totalDistKm / accessSpeed) * 60.0
        }

        val durationMin = totalMinutes.roundToInt().coerceAtLeast(3)
        val summary = if (pathEdges.isEmpty()) {
            "Corredor ${startNode.name}"
        } else {
            pathEdges.map { it.roadName }.distinct().take(3).joinToString(" → ")
        }

        return PathResult(
            distanceKm = totalDistKm,
            durationMin = durationMin,
            roadSummary = summary,
            polyline = points
        )
    }

    private fun edgeCost(
        segKm: Double,
        edge: RoadEdge,
        objective: RouteObjective,
        vehicleType: VehicleType
    ): Double = when (objective) {
        RouteObjective.MAIS_RAPIDA -> {
            val speed = (edge.avgSpeedKmh * vehicleType.speedMultiplier).coerceAtLeast(12.0)
            (segKm / speed) * 60.0
        }
        RouteObjective.MAIS_CURTA -> segKm
        RouteObjective.ECONOMICA -> segKm * edge.fuelPenalty
    }

    private fun heuristic(
        a: RoadNode,
        b: RoadNode,
        objective: RouteObjective,
        vehicleType: VehicleType
    ): Double {
        val km = GeoUtils.haversineKm(a.lat, a.lon, b.lat, b.lon)
        return when (objective) {
            RouteObjective.MAIS_RAPIDA -> (km / (72.0 * vehicleType.speedMultiplier)) * 60.0
            RouteObjective.MAIS_CURTA -> km
            RouteObjective.ECONOMICA -> km * 0.86
        }
    }
}
