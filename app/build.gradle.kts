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
        // 62 is the first that got out.
        versionCode = 63
        // 0.3.0 rather than the 0.2.1 that was waiting here. That number was set aside for a
        // correction over 0.2.0 -- which went out through the store on 30/08 and is what is on
        // phones -- and no bundle was ever uploaded carrying it, so it is free to move. What
        // followed is not a correction: the folder, the tabs, the margin every screen measures
        // from and the cast key are all drawn differently, and a phone that updates gets an app
        // it has to look at twice.
        versionName = "0.3.0"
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
