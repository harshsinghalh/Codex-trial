#!/usr/bin/env python3
"""Prepare an isolated Euthopiar + original Sakuga VFX Android CI build.
This deliberately does not pretend to recreate the missing Sakuga-only 1.8.1 source.
"""
from __future__ import annotations
import argparse
import pathlib
import re
import shutil

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--project", required=True)
    parser.add_argument("--sakuga", required=True)
    args = parser.parse_args()
    project, sakuga = pathlib.Path(args.project).resolve(), pathlib.Path(args.sakuga).resolve()
    manifest = project / "app/src/main/AndroidManifest.xml"
    buildfile = project / "app/build.gradle.kts"
    gallery = sakuga / "gallery/index.html"
    assert manifest.is_file() and buildfile.is_file() and gallery.is_file(), "Missing required Android/Sakuga files"

    target = project / "app/src/main/assets/sakuga_original"
    shutil.copytree(
        sakuga,
        target,
        dirs_exist_ok=True,
        ignore=shutil.ignore_patterns(".git", ".github", "node_modules", "*.map", "__pycache__"),
    )

    activity = project / "app/src/main/java/com/euthopiar/SakugaComponentsActivity.kt"
    activity.write_text(r'''package com.euthopiar

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button

/** Original Sakuga web components, isolated from the Euthopiar playback UI. */
class SakugaComponentsActivity : Activity() {
    private var browser: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(245, 243, 252))
        }
        val back = Button(this).apply {
            text = "Back"
            setOnClickListener { finish() }
            contentDescription = "Return to Euthopiar"
        }
        val title = TextView(this).apply {
            text = "Sakuga UI Components"
            textSize = 18f
            setTextColor(Color.rgb(29, 26, 74))
            gravity = android.view.Gravity.CENTER_VERTICAL
            contentDescription = "Sakuga UI Components"
        }
        header.addView(back)
        header.addView(title)
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val view = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (url == null) return true
                    if (url.startsWith("file:///android_asset/sakuga_original/")) return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                        catch (_: Exception) { }
                    }
                    return true
                }
            }
            loadUrl("file:///android_asset/sakuga_original/gallery/index.html")
        }
        browser = view
        root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onPause() {
        browser?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        browser?.onResume()
    }

    override fun onDestroy() {
        browser?.stopLoading()
        browser?.destroy()
        browser = null
        super.onDestroy()
    }
}
''', encoding="utf-8")

    xml = manifest.read_text(encoding="utf-8")
    insert = '''        <activity
            android:name=".SakugaComponentsActivity"
            android:exported="true"
            android:process=":sakuga"
            android:label="Sakuga UI Components"
            android:theme="@android:style/Theme.Material.Light.NoActionBar">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
'''
    assert "</application>" in xml
    if "SakugaComponentsActivity" not in xml:
        xml = xml.replace("</application>", insert + "    </application>")
    manifest.write_text(xml, encoding="utf-8")

    # Sakuga gallery uses a separate process. Avoid initializing player/addon engines
    # before an unrelated WebView component gallery becomes visible.
    application_source = project / "app/src/main/java/com/euthopiar/EuthopiarApp.kt"
    app_content = application_source.read_text(encoding="utf-8")
    app_marker = "    override fun onCreate() {\\n        super.onCreate()\\n"
    # The source uses literal newlines, not backslash escapes.
    app_marker = app_marker.replace("\\\\n", "\\n")
    if "SAKUGA_GALLERY_PROCESS_GUARD" not in app_content:
        assert app_marker in app_content, "Unable to locate EuthopiarApp.onCreate"
        guard = (
            "        // SAKUGA_GALLERY_PROCESS_GUARD: the component browser must not start media engines.\\n"
            "        val processName = if (android.os.Build.VERSION.SDK_INT >= 28) {\\n"
            "            android.app.Application.getProcessName()\\n"
            "        } else {\\n"
            "            (getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)\\n"
            "                ?.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName\\n"
            "        }\\n"
            "        if (processName?.endsWith(\\\":sakuga\\\") == true) return\\n"
        )
        app_content = app_content.replace(app_marker, app_marker + guard, 1)
        application_source.write_text(app_content, encoding="utf-8")


    gradle = buildfile.read_text(encoding="utf-8")
    assert 'applicationId = "com.euthopiar"' in gradle
    gradle = gradle.replace('applicationId = "com.euthopiar"', 'applicationId = "com.euthopiar.sakugaci"')
    # Do not claim update-compatibility with previously signed Sakuga builds.
    gradle = re.sub(r'versionName = "([^"]+)"', r'versionName = "\1-sakuga-ci"', gradle, count=1)
    buildfile.write_text(gradle, encoding="utf-8")
    assert (target / "gallery/index.html").is_file()
    assert (target / "slider/slider.js").is_file()
    assert (target / "input/input.js").is_file()
    assert (target / "progress/progress.js").is_file()
    print("Prepared isolated CI build with original Sakuga component gallery.")
    print("NOTE: Existing Euthopiar controls are NOT replaced by Sakuga; this is a build and package baseline.")

if __name__ == "__main__":
    main()
