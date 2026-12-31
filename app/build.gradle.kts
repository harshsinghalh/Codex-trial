import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.compose)
}
fun Map<*,*>.getValueForApp(key:String)=requireNotNull(this[key] as? String).also { require(it.isNotBlank()) }
val appId="io.openworkspace.android"
val firebaseConfig=providers.gradleProperty("firebaseConfig").orNull?.let {
    val config=JsonSlurper().parse(rootProject.file(it)) as Map<*,*>
    require("private_key" !in config && "project_info" in config) { "Expected Firebase Android client configuration" }
    config
}

android {
    namespace = appId
    compileSdk = 36
    defaultConfig {
        applicationId = namespace
        minSdk = 28
        targetSdk = 36
        versionCode = 7
        testInstrumentationRunner = "io.openworkspace.android.Journeys"
        versionName = "0.5.1"
    }
    providers.gradleProperty("appLinkHost").orNull?.let { domain ->
        require(domain.length <= 253 && domain.contains('.') && domain.split('.').all { it.matches(Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")) })
        sourceSets.getByName("release").manifest.srcFile("src/links/AndroidManifest.xml")
        defaultConfig.manifestPlaceholders["workspaceDomain"] = domain
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes {
        configureEach {
            firebaseConfig?.let{ config ->
                val project=config["project_info"] as Map<*,*>
                val pkg=appId+if(name=="debug")".debug" else ""
                val clients=config["client"] as List<*>
                val client=clients.map{it as Map<*,*>}.singleOrNull{
                    val info=it["client_info"] as Map<*,*>
                    (info["android_client_info"] as Map<*,*>)["package_name"]==pkg
                }
                if(client!=null){
                    val info=client["client_info"] as Map<*,*>
                    val key=(client["api_key"] as List<*>).first() as Map<*,*>
                    resValue("string","google_app_id",info.getValueForApp("mobilesdk_app_id"))
                    resValue("string","project_id",project.getValueForApp("project_id"))
                    resValue("string","gcm_defaultSenderId",project.getValueForApp("project_number"))
                    resValue("string","google_api_key",key.getValueForApp("current_key"))
                } else {
                    logger.warn("Push disabled for $pkg. No matching Firebase Android client.")
                }
            }
        }
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    lint { abortOnError = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform(libs.bom))
    implementation(libs.ui)
    implementation(libs.core)
    implementation(libs.annotations)
    implementation(libs.foundation)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.lifecycle)
    implementation(libs.model)
    implementation(libs.browser)
    implementation(libs.webkit)
    implementation(libs.http)
    implementation(libs.coroutines)
    implementation(libs.work)
    implementation(libs.messaging)
    testImplementation(libs.json)
    testImplementation(libs.junit)
}
tasks.withType<Test>().configureEach {
    if (name == "testDebugUnitTest") doLast {
        val file = layout.buildDirectory.file("integration/classpath.txt").get().asFile
        file.parentFile.mkdirs()
        file.writeText(classpath.asPath)
    }
}
