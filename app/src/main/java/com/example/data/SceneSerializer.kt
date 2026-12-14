package com.example.data

import com.example.engine.math.Vec2
import com.example.engine.math.Vec3
import com.example.engine.mesh.EdgeKey
import com.example.engine.mesh.Face3D
import com.example.engine.mesh.Mesh3D
import com.example.engine.mesh.ShapeKey
import com.example.engine.mesh.Vertex3D
import com.example.engine.rendering.HdriPreset
import com.example.engine.rendering.ShaderGraph
import com.example.engine.rendering.ShaderLink
import com.example.engine.rendering.ShaderNode
import com.example.engine.rendering.ShaderNodeType
import com.example.engine.rigging.AnimationTrack
import com.example.engine.rigging.Armature
import com.example.engine.rigging.Bone
import com.example.engine.rigging.BoneConstraint
import com.example.engine.rigging.BoneConstraintType
import com.example.engine.rigging.CurveInterpolation
import com.example.engine.rigging.IkChain
import com.example.engine.rigging.Keyframe
import com.example.engine.rigging.RigControlMode
import org.json.JSONArray
import org.json.JSONObject

data class SceneSnapshot(
    val mesh: Mesh3D,
    val armature: Armature,
    val tracks: List<AnimationTrack>,
    val shaderGraph: ShaderGraph,
    val hdriPreset: HdriPreset,
    val hdriRotationDeg: Float,
    val hdriStrength: Float
)

object SceneSerializer {

    fun encode(snapshot: SceneSnapshot): String {
        val root = JSONObject()
        // Mesh
        val meshObj = JSONObject()
        meshObj.put("name", snapshot.mesh.name)
        val vertsArr = JSONArray()
        for (v in snapshot.mesh.vertices) {
            val vo = JSONObject()
            vo.put("x", v.pos.x); vo.put("y", v.pos.y); vo.put("z", v.pos.z)
            vo.put("u", v.uv.x); vo.put("v", v.uv.y)
            if (v.boneWeights.isNotEmpty()) {
                val bw = JSONObject()
                v.boneWeights.forEach { (k, w) -> bw.put(k, w) }
                vo.put("bw", bw)
            }
            vertsArr.put(vo)
        }
        meshObj.put("vertices", vertsArr)

        val facesArr = JSONArray()
        for (f in snapshot.mesh.faces) {
            val fo = JSONObject()
            val idxArr = JSONArray()
            f.indices.forEach { idxArr.put(it) }
            fo.put("idx", idxArr)
            f.uvs?.let { uvs ->
                val uvArr = JSONArray()
                uvs.forEach { uv ->
                    uvArr.put(JSONArray().apply { put(uv.x); put(uv.y) })
                }
                fo.put("uvs", uvArr)
            }
            facesArr.put(fo)
        }
        meshObj.put("faces", facesArr)

        val creasesArr = JSONArray()
        snapshot.mesh.edgeCreases.forEach { (e, w) ->
            creasesArr.put(JSONObject().apply { put("a", e.a); put("b", e.b); put("w", w) })
        }
        meshObj.put("creases", creasesArr)

        val seamsArr = JSONArray()
        snapshot.mesh.seams.forEach { e ->
            seamsArr.put(JSONArray().apply { put(e.a); put(e.b) })
        }
        meshObj.put("seams", seamsArr)

        val skArr = JSONArray()
        snapshot.mesh.shapeKeys.forEach { sk ->
            val skObj = JSONObject()
            skObj.put("id", sk.id)
            skObj.put("name", sk.name)
            skObj.put("weight", sk.weight)
            val dObj = JSONObject()
            sk.deltas.forEach { (vIdx, d) ->
                dObj.put(vIdx.toString(), JSONArray().apply { put(d.x); put(d.y); put(d.z) })
            }
            skObj.put("deltas", dObj)
            skArr.put(skObj)
        }
        meshObj.put("shapeKeys", skArr)
        root.put("mesh", meshObj)

        // Armature
        val armObj = JSONObject()
        armObj.put("mode", snapshot.armature.controlMode.name)
        armObj.put("selBone", snapshot.armature.selectedBoneId ?: "")
        armObj.put("activeIk", snapshot.armature.activeIkChainId ?: "")
        val bonesArr = JSONArray()
        snapshot.armature.bones.forEach { b ->
            val bo = JSONObject()
            bo.put("id", b.id); bo.put("name", b.name); bo.put("parent", b.parentId ?: "")
            bo.put("hx", b.restHead.x); bo.put("hy", b.restHead.y); bo.put("hz", b.restHead.z)
            bo.put("tx", b.restTail.x); bo.put("ty", b.restTail.y); bo.put("tz", b.restTail.z)
            bo.put("rx", b.localRotDeg.x); bo.put("ry", b.localRotDeg.y); bo.put("rz", b.localRotDeg.z)
            val cArr = JSONArray()
            b.constraints.forEach { c ->
                cArr.put(JSONObject().apply {
                    put("id", c.id); put("type", c.type.name); put("target", c.targetBoneId)
                    put("inf", c.influence); put("min", c.minDeg); put("max", c.maxDeg)
                })
            }
            bo.put("constraints", cArr)
            bonesArr.put(bo)
        }
        armObj.put("bones", bonesArr)

        val ikArr = JSONArray()
        snapshot.armature.ikChains.forEach { ik ->
            ikArr.put(JSONObject().apply {
                put("id", ik.id); put("name", ik.name); put("tip", ik.tipBoneId)
                put("len", ik.chainLength); put("en", ik.enabled)
                put("tx", ik.targetPos.x); put("ty", ik.targetPos.y); put("tz", ik.targetPos.z)
            })
        }
        armObj.put("ikChains", ikArr)
        root.put("armature", armObj)

        // Tracks
        val tracksArr = JSONArray()
        snapshot.tracks.forEach { tr ->
            val to = JSONObject()
            to.put("id", tr.id); to.put("label", tr.label)
            to.put("targetId", tr.targetId); to.put("channel", tr.channel); to.put("color", tr.colorHex)
            val kArr = JSONArray()
            tr.keyframes.forEach { k ->
                kArr.put(JSONObject().apply {
                    put("f", k.frame); put("v", k.value); put("interp", k.interpolation.name)
                })
            }
            to.put("keys", kArr)
            tracksArr.put(to)
        }
        root.put("tracks", tracksArr)

        // Shader & HDRI
        val shObj = JSONObject()
        val nArr = JSONArray()
        snapshot.shaderGraph.nodes.forEach { n ->
            nArr.put(JSONObject().apply {
                put("id", n.id); put("type", n.type.name); put("x", n.posX); put("y", n.posY)
                put("scale", n.scale); put("fac", n.factor); put("met", n.metallic)
                put("rough", n.roughness); put("emit", n.emissionStrength); put("bump", n.bumpStrength)
                put("cA", n.colorA); put("cB", n.colorB); put("en", n.enabled)
            })
        }
        shObj.put("nodes", nArr)
        val lArr = JSONArray()
        snapshot.shaderGraph.links.forEach { l ->
            lArr.put(JSONObject().apply {
                put("id", l.id); put("fn", l.fromNodeId); put("fs", l.fromSocket)
                put("tn", l.toNodeId); put("ts", l.toSocket)
            })
        }
        shObj.put("links", lArr)
        root.put("shader", shObj)
        root.put("hdri", snapshot.hdriPreset.name)
        root.put("hdriRot", snapshot.hdriRotationDeg)
        root.put("hdriStr", snapshot.hdriStrength)

        return root.toString()
    }

    fun decode(json: String): SceneSnapshot {
        val root = JSONObject(json)
        val meshObj = root.getJSONObject("mesh")
        val vertsArr = meshObj.getJSONArray("vertices")
        val verts = (0 until vertsArr.length()).map { i ->
            val vo = vertsArr.getJSONObject(i)
            val bwMap = mutableMapOf<String, Float>()
            if (vo.has("bw")) {
                val bwObj = vo.getJSONObject("bw")
                bwObj.keys().forEach { k -> bwMap[k] = bwObj.getDouble(k).toFloat() }
            }
            Vertex3D(
                pos = Vec3(vo.getDouble("x").toFloat(), vo.getDouble("y").toFloat(), vo.getDouble("z").toFloat()),
                uv = Vec2(vo.getDouble("u").toFloat(), vo.getDouble("v").toFloat()),
                boneWeights = bwMap
            )
        }
        val facesArr = meshObj.getJSONArray("faces")
        val faces = (0 until facesArr.length()).map { i ->
            val fo = facesArr.getJSONObject(i)
            val idxArr = fo.getJSONArray("idx")
            val indices = (0 until idxArr.length()).map { j -> idxArr.getInt(j) }
            val uvs = if (fo.has("uvs")) {
                val uvArr = fo.getJSONArray("uvs")
                (0 until uvArr.length()).map { j ->
                    val pair = uvArr.getJSONArray(j)
                    Vec2(pair.getDouble(0).toFloat(), pair.getDouble(1).toFloat())
                }
            } else null
            Face3D(indices, uvs)
        }
        val creases = mutableMapOf<EdgeKey, Float>()
        val cArr = meshObj.optJSONArray("creases")
        if (cArr != null) {
            for (i in 0 until cArr.length()) {
                val o = cArr.getJSONObject(i)
                creases[EdgeKey.of(o.getInt("a"), o.getInt("b"))] = o.getDouble("w").toFloat()
            }
        }
        val seams = mutableSetOf<EdgeKey>()
        val sArr = meshObj.optJSONArray("seams")
        if (sArr != null) {
            for (i in 0 until sArr.length()) {
                val arr = sArr.getJSONArray(i)
                seams.add(EdgeKey.of(arr.getInt(0), arr.getInt(1)))
            }
        }
        val shapeKeys = mutableListOf<ShapeKey>()
        val skArr = meshObj.optJSONArray("shapeKeys")
        if (skArr != null) {
            for (i in 0 until skArr.length()) {
                val o = skArr.getJSONObject(i)
                val dObj = o.getJSONObject("deltas")
                val deltas = mutableMapOf<Int, Vec3>()
                dObj.keys().forEach { k ->
                    val arr = dObj.getJSONArray(k)
                    deltas[k.toInt()] = Vec3(arr.getDouble(0).toFloat(), arr.getDouble(1).toFloat(), arr.getDouble(2).toFloat())
                }
                shapeKeys.add(ShapeKey(o.getString("id"), o.getString("name"), o.getDouble("weight").toFloat(), deltas))
            }
        }
        val mesh = Mesh3D(
            name = meshObj.getString("name"),
            vertices = verts,
            faces = faces,
            edgeCreases = creases,
            seams = seams,
            shapeKeys = shapeKeys
        ).recomputeNormals()

        val armObj = root.getJSONObject("armature")
        val bonesArr = armObj.getJSONArray("bones")
        val bones = (0 until bonesArr.length()).map { i ->
            val bo = bonesArr.getJSONObject(i)
            val bcArr = bo.optJSONArray("constraints")
            val constraints = mutableListOf<BoneConstraint>()
            if (bcArr != null) {
                for (j in 0 until bcArr.length()) {
                    val co = bcArr.getJSONObject(j)
                    constraints.add(
                        BoneConstraint(
                            id = co.getString("id"),
                            type = BoneConstraintType.valueOf(co.getString("type")),
                            targetBoneId = co.optString("target", ""),
                            influence = co.getDouble("inf").toFloat(),
                            minDeg = co.getDouble("min").toFloat(),
                            maxDeg = co.getDouble("max").toFloat()
                        )
                    )
                }
            }
            Bone(
                id = bo.getString("id"),
                name = bo.getString("name"),
                parentId = bo.getString("parent").ifBlank { null },
                restHead = Vec3(bo.getDouble("hx").toFloat(), bo.getDouble("hy").toFloat(), bo.getDouble("hz").toFloat()),
                restTail = Vec3(bo.getDouble("tx").toFloat(), bo.getDouble("ty").toFloat(), bo.getDouble("tz").toFloat()),
                localRotDeg = Vec3(bo.getDouble("rx").toFloat(), bo.getDouble("ry").toFloat(), bo.getDouble("rz").toFloat()),
                constraints = constraints
            )
        }
        val ikArr = armObj.getJSONArray("ikChains")
        val ikChains = (0 until ikArr.length()).map { i ->
            val io = ikArr.getJSONObject(i)
            IkChain(
                id = io.getString("id"),
                name = io.getString("name"),
                tipBoneId = io.getString("tip"),
                chainLength = io.getInt("len"),
                targetPos = Vec3(io.getDouble("tx").toFloat(), io.getDouble("ty").toFloat(), io.getDouble("tz").toFloat()),
                enabled = io.getBoolean("en")
            )
        }
        val armature = Armature(
            bones = bones,
            ikChains = ikChains,
            selectedBoneId = armObj.optString("selBone", "").ifBlank { null },
            activeIkChainId = armObj.optString("activeIk", "").ifBlank { null },
            controlMode = RigControlMode.valueOf(armObj.optString("mode", RigControlMode.FK.name))
        )

        val tracksArr = root.getJSONArray("tracks")
        val tracks = (0 until tracksArr.length()).map { i ->
            val to = tracksArr.getJSONObject(i)
            val kArr = to.getJSONArray("keys")
            val keys = (0 until kArr.length()).map { j ->
                val ko = kArr.getJSONObject(j)
                Keyframe(
                    frame = ko.getInt("f"),
                    value = ko.getDouble("v").toFloat(),
                    interpolation = CurveInterpolation.valueOf(ko.optString("interp", CurveInterpolation.BEZIER.name))
                )
            }
            AnimationTrack(
                id = to.getString("id"),
                label = to.getString("label"),
                targetId = to.getString("targetId"),
                channel = to.getString("channel"),
                colorHex = to.getLong("color"),
                keyframes = keys
            )
        }

        val shObj = root.getJSONObject("shader")
        val nArr = shObj.getJSONArray("nodes")
        val nodes = (0 until nArr.length()).map { i ->
            val no = nArr.getJSONObject(i)
            ShaderNode(
                id = no.getString("id"),
                type = ShaderNodeType.valueOf(no.getString("type")),
                posX = no.getDouble("x").toFloat(),
                posY = no.getDouble("y").toFloat(),
                scale = no.getDouble("scale").toFloat(),
                factor = no.getDouble("fac").toFloat(),
                metallic = no.getDouble("met").toFloat(),
                roughness = no.getDouble("rough").toFloat(),
                emissionStrength = no.getDouble("emit").toFloat(),
                bumpStrength = no.getDouble("bump").toFloat(),
                colorA = no.getInt("cA"),
                colorB = no.getInt("cB"),
                enabled = no.getBoolean("en")
            )
        }
        val lArr = shObj.getJSONArray("links")
        val links = (0 until lArr.length()).map { i ->
            val lo = lArr.getJSONObject(i)
            ShaderLink(lo.getString("id"), lo.getString("fn"), lo.getString("fs"), lo.getString("tn"), lo.getString("ts"))
        }

        return SceneSnapshot(
            mesh = mesh,
            armature = armature,
            tracks = tracks,
            shaderGraph = ShaderGraph(nodes, links, nodes.firstOrNull { it.type == ShaderNodeType.PRINCIPLED_BSDF }?.id),
            hdriPreset = HdriPreset.valueOf(root.optString("hdri", HdriPreset.STUDIO_SOFTBOX.name)),
            hdriRotationDeg = root.optDouble("hdriRot", 25.0).toFloat(),
            hdriStrength = root.optDouble("hdriStr", 1.15).toFloat()
        )
    }
}
