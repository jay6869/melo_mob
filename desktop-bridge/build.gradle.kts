plugins { java; application }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
application { mainClass = "app.melo.desktop.CatalogueBridge" }
dependencies {
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.3")
    implementation("org.json:json:20250517")
}
tasks.register<Copy>("bundle") {
    dependsOn(tasks.jar)
    from(configurations.runtimeClasspath)
    from(tasks.jar)
    into(layout.projectDirectory.dir("../desktop/resources/engine"))
}
