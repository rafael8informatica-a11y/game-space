plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// versionCode sempre crescente (minutos desde 1970) para o Android aceitar a atualização por cima.
val vCode = (project.findProperty("vCode") as String?)?.toIntOrNull() ?: (System.currentTimeMillis() / 60000).toInt()
val vName = (project.findProperty("vName") as String?) ?: "1.0.dev"
val ksFile = file("gamebooster.keystore")

android {
    namespace = "com.gamebooster"
    compileSdk = 34
    defaultConfig { applicationId = "com.gamebooster"; minSdk = 26; targetSdk = 34; versionCode = vCode; versionName = vName }
    signingConfigs {
        // Chave fixa: todas as versões ficam com a mesma assinatura, então dá para instalar por cima sem desinstalar.
        if (ksFile.exists()) create("app") { storeFile = ksFile; storePassword = "gamebooster"; keyAlias = "gamebooster"; keyPassword = "gamebooster" }
    }
    buildTypes {
        getByName("debug") { if (ksFile.exists()) signingConfig = signingConfigs.getByName("app") }
        getByName("release") {
            signingConfig = if (ksFile.exists()) signingConfigs.getByName("app") else signingConfigs.getByName("debug")
            isMinifyEnabled = false; isShrinkResources = false
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += listOf("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions") }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
