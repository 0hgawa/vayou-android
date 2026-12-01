plugins {
    id("vayou.android.application")
    id("vayou.android.compose")
    id("vayou.hilt")
}

android {
    namespace = "dev.vayou"

    defaultConfig {
        applicationId = "dev.vayou"
        // Carried over, not restarted: a rewrite that ships as version 1 is a different app to
        // every phone that already has this one. 58 is what the store hands out; 59, 60 and 61 are
        // gone, because the store spends a number when a bundle is uploaded and not when one is
        // released, and neither discarding a draft nor withdrawing one from review hands it back.
        // 62 is the first that got out, and 63 is what production is serving now -- read off the
        // console rather than off this file, which had 63 down as still unspent and was wrong.
        // 64 is 0.3.0, in production.
        versionCode = 65
        // 0.3.0 rather than the 0.2.2 that would follow what is on phones. 0.2.1 was a correction
        // and this is not one: the folder, the tabs, the margin every screen measures from and the
        // cast key are all drawn differently, and a phone that updates gets an app it has to look
        // at twice.
        // 0.3.1: the audio player grows out of the bar, and pictures are decoded at the size
        // they are drawn.
        versionName = "0.3.1"
    }

    buildTypes {
        /**
         * The release build, signed with the debug key so it can be installed on a phone without
         * the release keystore.
         *
         * It exists to be compared against: a debug build has no R8 and is `debuggable`, and in
         * Compose that is several times slower to open a sheet. Measuring one against the other
         * release measures the two apps rather than the two build types.
         *
         * The same package as the debug build, so it replaces it rather than becoming a third
         * icon -- and so it never collides with a copy installed from the store, which carries a
         * different signature and would refuse it.
         */
        create("comparable") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            matchingFallbacks.add("release")
        }
    }
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.data)
    implementation(projects.core.imageloader)
    implementation(projects.core.model)
    implementation(projects.core.media)
    implementation(projects.core.ui)
    implementation(projects.feature.library)
    implementation(projects.feature.music)
    implementation(projects.feature.network)
    implementation(projects.feature.settings)
    implementation(projects.feature.player)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // Which of the bar and the rail the window is wide enough for.
    implementation(libs.androidx.compose.material3.windowSizeClass)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.accompanist.permissions)
    implementation(libs.coil.compose)
    // Coil 3 ships no network client of its own: without this on the classpath it fetches nothing
    // over http, and every station logo and remote cover is a blank square.
    implementation(libs.coil.network.okhttp)
}
