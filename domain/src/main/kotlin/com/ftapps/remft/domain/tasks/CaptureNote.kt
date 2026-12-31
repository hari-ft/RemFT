package com.ftapps.remft.domain.tasks

data class CaptureFile(val id: String, val name: String, val mime: String)

object CaptureNote {
    fun markdown(description: String?, checklist: List<ChecklistItem>, files: List<CaptureFile>): String? {
        if (checklist.isEmpty() && files.isEmpty()) return description
        return listOf(
            description.orEmpty().trimEnd(),
            checklist.joinToString("\n") { "- [${if (it.isDone) "x" else " "}] ${it.title}" },
            files.joinToString("\n", transform = ::link),
        ).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    private fun link(file: CaptureFile): String {
        val name = file.name.replace("[", "(").replace("]", ")")
        val picture = if (file.mime.startsWith("image/")) "!" else ""
        return "$picture[$name](${DeepLinks.SCHEME}://file/${file.id})"
    }
}
