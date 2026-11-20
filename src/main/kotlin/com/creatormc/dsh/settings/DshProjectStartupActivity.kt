package com.creatormc.dsh.settings

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DshProjectStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        withContext(Dispatchers.IO) {
            if (!project.isDisposed) {
                project.getService(DshProjectProcessService::class.java).startIfEnabled()
            }
        }
    }
}
