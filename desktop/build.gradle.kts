plugins { kotlin("jvm"); application }
dependencies { implementation(project(":core")) }
application { mainClass.set("lab.MainKt") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
