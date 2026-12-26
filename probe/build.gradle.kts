repositories { maven { url = uri("http://localhost:8765/"); isAllowInsecureProtocol = true } }
val x = configurations.create("x")
dependencies { add("x", "a:b:1") }
tasks.register("get") { val f = files(x); doLast { println("GOT " + f.files.map { it.name }) } }
