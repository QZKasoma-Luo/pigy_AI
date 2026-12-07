import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "io.github.qzkasomaluo.pigyai"
    compileSdk = 37
    // Compose 1.13.1 (BOM 2026.12.00) requires compiling against API 37.1 or later.
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "io.github.qzkasomaluo.pigyai"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // ProcessLifecycleOwner drives the app-lock timer (background/foreground).
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Tink provides HKDF-SHA256 for key derivation and, later, the AES-256-GCM-HKDF
    // streaming construction for file encryption (see docs/SECURITY_DESIGN.md).
    implementation(libs.tink.android)

    // SQLCipher encrypts the whole SQLite database. Its POM declares androidx.sqlite
    // only as a runtime dependency, so the interface is added here for compile time
    // (see docs/SECURITY_DESIGN.md).
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    // Plaintext, non-sensitive app-lock settings that must be readable while locked.
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

/**
 * Least-privilege guard: compares the permissions in the merged manifest (the app's own plus
 * everything its libraries bring in) with permissions-allowlist.txt and fails on any difference.
 */
abstract class VerifyPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @TaskAction
    fun verify() {
        val allowed = allowlist.get().asFile.readLines()
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .toSortedSet()

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val document = factory.newDocumentBuilder().parse(mergedManifest.get().asFile)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val requested = sortedSetOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                requested += (nodes.item(i) as Element).getAttributeNS(androidNs, "name")
            }
        }

        val unexpected = requested - allowed
        val stale = allowed - requested
        if (unexpected.isNotEmpty() || stale.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("The merged manifest does not match app/permissions-allowlist.txt.")
                    if (unexpected.isNotEmpty()) appendLine("  Requested but not allowed: $unexpected")
                    if (stale.isNotEmpty()) appendLine("  Allowed but no longer requested: $stale")
                    append("  Remove the permission, or update the allowlist with a reason in the same commit.")
                },
            )
        }
        logger.lifecycle("Permissions match the allowlist (${requested.size}): ${requested.joinToString()}")
    }
}

androidComponents {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        tasks.register<VerifyPermissionsTask>("verify${variantName}Permissions") {
            group = "verification"
            description = "Checks the merged ${variant.name} manifest against permissions-allowlist.txt."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowlist.set(layout.projectDirectory.file("permissions-allowlist.txt"))
        }
    }
}
