package io.openworkspace.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Runs only on a clean, disposable debug install. Never captures browser credentials. */
class Journeys : Instrumentation() {
    private var flow = "start"
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        flow = arguments?.getString("flow") ?: "start"
        start()
    }
    private fun report(message: String) = sendStatus(1, Bundle().apply { putString("step", message) })
    private fun locate(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null)return null
        if ((node.text?.toString() == label || node.contentDescription?.toString() == label || (label == "input" && node.isEditable)) && node.isVisibleToUser)return node
        for (n in 0 until node.childCount)locate(node.getChild(n), label)?.let { return it }
        return null
    }
    private fun await(label: String): AccessibilityNodeInfo {
        val limit = SystemClock.elapsedRealtime() + 120000
        while (SystemClock.elapsedRealtime() < limit) {
            val root = uiAutomation.rootInActiveWindow
            if (root?.packageName?.toString() == targetContext.packageName) {
                locate(root, label)?.let { return it }
            }
            SystemClock.sleep(400)
        }
        error("Timed out waiting for $label")
    }
    private fun click(label: String) {
        var node = await(label)
        while (!node.isClickable)node = checkNotNull(node.parent)
        check(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(800)
    }
    private fun enter(value: String) {
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        check(await("input").performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        SystemClock.sleep(500)
    }
    private fun capture(name:String) {
        SystemClock.sleep(1300)
        val bitmap=checkNotNull(uiAutomation.takeScreenshot())
        targetContext.openFileOutput("$name.png",0).use { out ->
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out))
        }
        bitmap.recycle()
        report("Captured $name")
    }
    private fun consent():Intent {
        val app=targetContext.applicationContext as WorkspaceApp
        check(app.session()==null)
        val attempt=app.login.begin(app.login.probe("http://127.0.0.1:4999"))
        val dir=targetContext.filesDir
        val req=dir.resolve("authorize.tmp")
        val reply=dir.resolve("return.link")
        check(!reply.exists())
        req.writeText(attempt.authorization().toString())
        check(req.renameTo(dir.resolve("authorize.link")))
        val deadline=SystemClock.elapsedRealtime()+180000L
        while (!reply.isFile && SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(300)
        val data=reply.readText().trim()
        check(reply.delete())
        return Intent(targetContext,MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(android.net.Uri.parse(data)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    private fun signedJourney(){
        if(flow=="signed")startActivitySync(consent()) else startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        await("Your workspace")
        await("Recent files")
        SystemClock.sleep(2000)
        report("Authenticated home")
        capture("home")
        click("Drive")
        await("Design reviews")
        capture("drive")
        click("Design reviews")
        await("Field report")
        report("Opened a nested Drive folder")
        capture("folder")
        click("Tasks")
        await("Review launch notes")
        capture("tasks")
        click("Add task")
        val name="Review on Android "+SystemClock.uptimeMillis()
        enter(name)
        click("Create")
        await(name)
        report("Created task visible after server refresh")
        capture("task-created")
        click("Chat")
        await("Design studio")
        click("Design studio")
        await("Write a message")
        SystemClock.sleep(1300)
        capture("chat")
        click("Write a message")
        enter("Review the report")
        click("Keep draft on device")
        await("Draft saved on this device.")
        click("Write a message")
        await("Review the report")
        report("Recovered unsent draft")
        capture("draft")
        click("Discard draft")
        await("Draft discarded.")
    }
    override fun onStart() {
        var stage = "launch"
        try {
            check(targetContext.packageName == "io.openworkspace.android.debug")
            if(flow in setOf("signed","resume")){
                stage=flow
                signedJourney()
                finish(Activity.RESULT_OK,Bundle().apply{putString("result","PASS")})
                return
            }
            val launched = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
            if (flow == "personal") {
                stage = "personal entry"
                await("Open personal space")
                capture("connect")
                click("Open personal space")
                await("Choose project file")
                capture("personal")
                stage = "personal example data"
                val fixture = PersonalFixture(targetContext.applicationContext as WorkspaceApp)
                fixture.prepare()
                try {
                    runOnMainSync { fixture.attach(launched) }
                    await("The reading corner")
                    capture("home")
                    stage = "personal navigation"
                    click("Tasks")
                    await("Return library books")
                    capture("tasks")
                    click("Calendar")
                    await("Upcoming")
                    await("Return library books")
                    capture("upcoming")
                    click("Drive")
                    await("Reading list.pdf")
                    capture("files")
                    click("Home")
                    await("The reading corner")
                    click("The reading corner")
                    await("Close editor")
                    capture("note")
                    click("Close editor")
                    await("New note")
                    report("Personal navigation and note editor")
                    stage = "personal stress"
                    repeat(12) {
                        click("Tasks")
                        await("Return library books")
                        click("Home")
                        await("The reading corner")
                        if (it % 3 == 2) report("Completed ${(it+1)*2} tab changes")
                    }
                } finally {
                    fixture.close()
                }
                finish(Activity.RESULT_OK, Bundle().apply { putString("result","PASS") })
                return
            }
            await("Check workspace")
            report("First run rendered")
            capture("connect")
            stage = "preferences"
            click("Settings")
            await("Reduce transparency")
            capture("settings")
            click("Midnight Aurora")
            click("Go back")
            await("Check workspace")
            report("Appearance and back navigation")
            stage = "origin rejection"
            enter("http://invalid.example")
            click("Check workspace")
            await("Enter an HTTPS workspace address without a path, user name or password.")
            report("Insecure origin refused")
            stage = "discovery"
            enter("http://127.0.0.1:4999")
            click("Check workspace")
            await("Sign in with browser")
            report("Discovery on loopback")
            capture("discovery")
            finish(Activity.RESULT_OK, Bundle().apply { putString("result", "PASS") })
        } catch (e: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("result", "FAIL $stage ${e.javaClass.simpleName}") })
        }
    }
}
