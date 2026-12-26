package com.vault.app

// Folders are paths such as "Work/Servers"
fun under(path: String, root: String) = path == root || path.startsWith("$root/")
fun parents(path: String) = path.split("/").runningReduce { a, b -> "$a/$b" }

fun Data.delete(roots: List<String>, ids: Set<String>): Data {
    val now = System.currentTimeMillis()
    val real = roots.filter { it != "General" }
    fun hit(p: String) = real.any { under(p, it) }
    val removed = (folders.filter { hit(it) } + real).distinct()
    val (out, keep) = items.partition { it.id in ids || hit(it.folder) }
    return copy(folders = folders - removed.toSet(), items = keep, bin = bin + out.map { it.copy(deletedAt = now) },
        gone = gone + removed.associateWith { now })
}

fun Data.move(roots: List<String>, ids: Set<String>, to: String): Data {
    var d = copy(items = items.map { if (it.id in ids && to.isNotEmpty()) it.copy(folder = to) else it })
    for (root in roots.filter { it != "General" && !under(to, it) }) {
        val name = root.substringAfterLast('/')
        val target = if (to.isEmpty()) name else "$to/$name"
        fun re(p: String) = if (under(p, root)) target + p.removePrefix(root) else p
        d = d.copy(folders = (d.folders.map { re(it) } + target).distinct(), items = d.items.map { it.copy(folder = re(it.folder)) },
            bin = d.bin.map { it.copy(folder = re(it.folder)) }, pins = d.pins.map { re(it) }.toSet(), locks = d.locks.mapKeys { re(it.key) })
    }
    return d
}

fun Data.restoreFolder(root: String): Data {
    val paths = gone.keys.filter { under(it, root) }
    val (back, rest) = bin.partition { under(it.folder, root) }
    return copy(folders = (folders + parents(root) + paths).distinct(), items = items + back.map { it.copy(deletedAt = 0) },
        bin = rest, gone = gone - (paths + parents(root)).toSet())
}
