plugins { java }

dependencies { implementation(gradleApi()) }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// The SDK build also needs the downloader when testing an older published plugin.
sourceSets.main {
    java.srcDir("../mpv-gradle-plugin/src/main/java")
    java.include("com/guyuuan/kmp/mpv/download/**")
    resources.srcDir("../mpv-gradle-plugin/src/main/resources")
    resources.include("mpv-native.properties")
}
