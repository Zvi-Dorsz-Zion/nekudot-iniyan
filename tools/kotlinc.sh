#!/bin/sh
# Kotlin 1.9.22 compiler, run from the supplied jars (+ the JetBrains annotations jar the compiler JVM needs on its own classpath)
UP=${UPLOADS:-/mnt/user-data/uploads}
ANN=${ANNOTATIONS_JAR:-/usr/share/java/org.jetbrains.annotations-java8.jar}
exec java -Xmx2g -Xss8m -cp "$UP/kotlin-compiler-1_9_22.jar:$UP/kotlin-stdlib-1_9_22.jar:$UP/trove4j.jar:$ANN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect "$@"
