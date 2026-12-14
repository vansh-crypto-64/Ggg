package com.example.data

import kotlinx.coroutines.flow.Flow

class SceneRepository(private val sceneDao: SceneDao) {
    val savedScenes: Flow<List<SceneEntity>> = sceneDao.observeAllScenes()

    suspend fun saveScene(id: Long?, title: String, snapshot: SceneSnapshot): Long {
        val entity = SceneEntity(
            id = id ?: 0L,
            title = title,
            triangleCount = snapshot.mesh.triangleCount(),
            vertexCount = snapshot.mesh.vertices.size,
            boneCount = snapshot.armature.bones.size,
            payloadJson = SceneSerializer.encode(snapshot),
            updatedAt = System.currentTimeMillis()
        )
        return sceneDao.upsertScene(entity)
    }

    suspend fun deleteScene(id: Long) {
        sceneDao.deleteScene(id)
    }
}
