package dev.lantern.core

import java.io.File

private var count = 0
private fun test(value: Boolean, label: String) { check(value) { "FAILED: $label" }; count++ }

fun main(args: Array<String>) {
    test(Json.parse("""{"a":[1,true,null,"x\n\u0041"]}""") == mapOf("a" to listOf(1.0, true, null, "x\nA")), "json")
    listOf("{", "[1,]", "{\"a\":1}x", "\"abc", "[".repeat(100)).forEach {
        test(runCatching { Json.parse(it) }.exceptionOrNull() is IllegalArgumentException, "rejects $it")
    }

    test(Repo.parse("https://github.com/a/b.git") == Repo("a", "b"), "repo url")
    test(Repo.parse("a/b@v1") == Repo("a", "b", "v1"), "repo ref")
    test(Repo.parse("a/..") == null && Repo.parse("a/b@../x") == null && Repo.parse("nope") == null, "bad repo")

    val base = "https://example.com/r/plugins.json"
    test(resolveUrl(base, "movies.json") == "https://example.com/r/movies.json", "relative")
    test(resolveUrl(base, "file:///etc/hosts") == null, "no file urls")
    test(resolveUrl(base, "http://example.com/a.mp4") == null, "no cleartext")
    test(resolveUrl(base, "magnet:?xt=urn:btih:abc") != null, "magnet")

    val files = mapOf(
        "plugins.json" to """{"schema":1,"name":"Demo","plugins":["ok.json","bad.json"]}""",
        "ok.json" to """{"id":"ok","name":"OK","items":[{"id":"1","title":"A","url":"a.mp4"},{"id":"2","title":"B","url":"file:///x"}]}""",
        "bad.json" to "not json",
    )
    val result = RepositoryLoader { files.getValue(it.substringAfterLast('/')) }.load(Repo("a", "b"))
    test(result.plugins.single().items.single().id == "1", "keeps good entries")
    test(result.errors.size == 2, "reports bad ones")

    // The shipped sample repository must load cleanly.
    val sample = File(args.firstOrNull() ?: "sample-repo")
    val shipped = RepositoryLoader { File(sample, it.substringAfterLast('/')).readText() }.load(Repo("a", "b"))
    test(shipped.errors.isEmpty() && shipped.plugins.single().items.size == 2, "sample repo ${shipped.errors}")

    val map = PieceMap(fileOffset = 150, fileSize = 300, pieceLength = 100)
    test(map.pieceAt(0) == 1 && map.lastPiece == 4, "pieces")
    test(map.readable(0) == 50 && map.readable(50) == 100 && map.readable(250) == 50 && map.readable(300) == 0, "readable")
    test(map.window(200, 10) == 3..4, "window clamps")
    test(pickVideo(listOf("a.txt" to 900L, "b.mp4" to 10L, "c.mkv" to 20L)) == 2, "largest video")
    test(pickVideo(listOf("a.txt" to 1L)) == null, "no video")

    println("$count checks passed")
}
