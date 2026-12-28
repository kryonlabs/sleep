package xyz.waozi.sleep

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map

private const val OPEN_DIARY = "xyz.waozi.sleep.OPEN_DIARY"
private const val OPEN_RELAX = "xyz.waozi.sleep.OPEN_RELAX"

private fun Context.publishShortcuts() {
    val manager = getSystemService(ShortcutManager::class.java) ?: return
    val actions = listOf(AlarmClock.ACTION_SET_ALARM to "New alarm", AlarmClock.ACTION_SHOW_ALARMS to "Alarms",
        OPEN_DIARY to "Sleep log", OPEN_RELAX to "Sleep sounds").take(manager.maxShortcutCountPerActivity)
    if (manager.dynamicShortcuts.sortedBy { it.rank }.map { it.id to it.shortLabel.toString() } == actions) return
    manager.setDynamicShortcuts(actions.mapIndexed { rank, (action, label) ->
        ShortcutInfo.Builder(this, action).setShortLabel(label).setRank(rank)
            .setIcon(AndroidIcon.createWithResource(this, R.drawable.moon))
            .setIntent(Intent(this, MainActivity::class.java).setAction(action)).build()
    })
}

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Intent?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming = intent
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(0xff11182d.toInt()),
        )
        if (savedInstanceState == null) {
            incoming = intent
            app.scope.launch(Dispatchers.IO) { applicationContext.publishShortcuts() }
        }
        setContent { SleepTheme { SleepHome(incoming) { incoming = null } } }
    }
}

@Composable
private fun tick(period: Long = 1000L): Long {
    val stamp by
        produceState(now(), period) {
            while (true) {
                delay(period - now() % period)
                value = now()
            }
        }
    return stamp
}

@Composable
private fun SleepHome(incoming: Intent?, handled: () -> Unit) {
    val ctx = LocalContext.current
    val store = ctx.app.store
    val nights by remember { store.nights() }.collectAsStateWithLifecycle(emptyList())
    val wakes by remember { store.alarms() }.collectAsStateWithLifecycle(emptyList())
    val goal by
        remember { ctx.settings.data.map { it[goalKey] ?: 480 } }.collectAsStateWithLifecycle(480)
    val sonarBusy by Sonar.busy.collectAsStateWithLifecycle()
    val recording by Tracker.running.collectAsStateWithLifecycle()
    val ringing by Ringer.ringing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var editingId by rememberSaveable { mutableStateOf<Int?>(null) }
    var suggested by rememberSaveable { mutableStateOf<Wake?>(null) }
    val edit = editingId?.let { id -> if (id == 0) suggested ?: Wake(0, 420) else wakes.find { it.id == id } }
    var dreams by rememberSaveable { mutableStateOf(false) }
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var addingNight by rememberSaveable { mutableStateOf(false) }
    var editingNight by rememberSaveable { mutableStateOf<Long?>(null) }
    var patterns by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf(false) }
    var exact by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<(() -> Unit)?>(null) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) action?.invoke()
            else
                scope.launch {
                    snack.showSnackbar("Allow notifications for tracking and alarm controls.")
                }
            action = null
        }
    fun withNotifications(block: () -> Unit) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            action = block
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else block()
    }
    fun save(w: Wake) {
        if (w.enabled && w.fixedAt in 1..now()) {
            scope.launch { snack.showSnackbar("Choose a future alarm time.") }
            return
        }
        if (w.enabled && !ctx.allowed()) {
            exact = true
            return
        }
        val persist: () -> Unit = {
            scope.launch {
                try {
                    ctx.change(w)
                    editingId = null
                } catch (_: SecurityException) {
                    exact = true
                }
            }
            Unit
        }
        if (w.enabled) withNotifications(persist) else persist()
    }
    val tabs =
        listOf(
            "Tonight" to Icons.Rounded.Bedtime,
            "Alarms" to Icons.Rounded.Alarm,
            "Sleep log" to Icons.Rounded.AutoGraph,
            "Relax" to Icons.Rounded.Spa,
            "Settings" to Icons.Rounded.Settings,
        )
    val activeNight = remember { derivedStateOf { nights.firstOrNull { it.end == 0L } } }
    val history = remember(nights) { nights.filter { it.end != 0L } }
    val visible = remember(history, query) { if (query.isBlank()) history else history.filter { it.matches(query) } }
    val stamp = tick(60_000L)
    val next = if (page == 0) remember(wakes, stamp) {
        wakes.asSequence().filter { it.enabled }.minByOrNull { it.next(stamp) }
    } else null
    val healthStatus = if (page == 2 || page == 4) rememberHealthStatus() else null
    val healthAvailable = healthStatus == HealthConnectClient.SDK_AVAILABLE
    // Keep each tab's list position across navigation and activity recreation.
    val scrolls = tabs.map { rememberLazyListState() }
    // A previous lazy layout may still measure after a tap. Its content must
    // keep the same tab as its state or a shorter list clamps the saved index.
    val displayedPage = page
    val scroll = scrolls[displayedPage]
    LaunchedEffect(incoming) {
        if (incoming != null) {
            if (editingId == null && !addingNight && editingNight == null) {
                when (incoming.action) {
                    OPEN_DIARY -> page = 2
                    OPEN_RELAX -> page = 3
                    AlarmClock.ACTION_SHOW_ALARMS -> page = 1
                    AlarmClock.ACTION_SET_ALARM -> {
                        page = 1
                        suggested = alarmDraftFrom(incoming)
                        editingId = 0
                    }
                    Intent.ACTION_MAIN -> page = 0
                }
                scrolls[page].requestScrollToItem(0)
            }
            handled()
        }
    }
    LaunchedEffect(nights, wakes) { ctx.refreshWidget() }
    BackHandler(page != 0) {
        if (page == 2 && searching) {
            searching = false
            query = ""
            scroll.requestScrollToItem(0)
        } else page = 0
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar(containerColor = Color(0xff11182d), tonalElevation = 0.dp) {
                tabs.forEachIndexed { index, pair ->
                    NavigationBarItem(
                        selected = page == index,
                        onClick = {
                            if (page == index) scroll.requestScrollToItem(0) else page = index
                        },
                        icon = { Icon(pair.second, null) },
                        label = { Text(pair.first, maxLines = 1, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(selectedIconColor = night, indicatorColor = lilac,
                            selectedTextColor = lilac, unselectedIconColor = dim, unselectedTextColor = dim),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xff1a2040), night, night)))
                .padding(padding).consumeWindowInsets(padding).imePadding(),
            state = scroll,
            contentPadding = PaddingValues(16.dp, 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            day(stamp).format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                            color = dim,
                        )
                        Text(tabs[displayedPage].first, fontSize = 35.sp, lineHeight = 42.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (displayedPage == 2) IconButton({ dreams = true }) {
                        Icon(Icons.Rounded.AutoAwesome, "Dream diary", tint = dawn)
                    }
                    if (displayedPage == 2) IconButton({ searching = !searching; query = "" }) {
                        Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, "Search sleep log")
                    }
                    IconButton(onClick = { target = true }) {
                        Icon(Icons.Rounded.TrackChanges, "Sleep goal", tint = lilac)
                    }
                }
            }
            if (ringing != null)
                item {
                    Button({ ctx.startActivity(Intent(ctx, RingingActivity::class.java)) }) {
                        Text("Open ringing alarm")
                    }
                }
            when (displayedPage) {
                // These cards are bounded. Keep permission launchers and charts mounted
                // across swipes instead of recreating them during a fling.
                0 -> item("tonight") {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        val active = activeNight.value
                        Sky(active, stamp, goal, recording, sonarBusy) {
                            val service = Intent(ctx, Tracker::class.java)
                            if (active != null || sonarBusy)
                                ctx.startForegroundService(service.setAction(Tracker.STOP))
                            else withNotifications { ctx.startForegroundService(service) }
                        }
                        CardBox {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { suggested = null; editingId = next?.id ?: 0 }
                                    .padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Emblem(Icons.Rounded.Alarm, dawn)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Next alarm", color = dim)
                                    Text(
                                        next?.let {
                                            val time = it.next(stamp)
                                            "${clock(time).format(timeFormat)}  ·  ${day(time).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
                                        } ?: "Set an alarm",
                                        fontSize = 21.sp,
                                    )
                                    if (next != null) {
                                        val bedtime = next.next(stamp) - goal * 60000L
                                        Text(if (bedtime >= stamp) "Bed by ${clock(bedtime).format(timeFormat)}" else
                                            "${duration((next.next(stamp) - stamp) / 60000)} left", color = mint)
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, "Edit next alarm")
                            }
                        }
                        val recent = history.firstOrNull()
                        if (active == null && recent != null && stamp - recent.end in 0L..21600000L) {
                            CardBox {
                                Text("Morning review", style = MaterialTheme.typography.titleMedium)
                                Text("${duration(recent.minutes())} recorded · ${clock(recent.start).format(timeFormat)} – ${clock(recent.end).format(timeFormat)}", color = mint)
                                Review(recent, store)
                                TextButton({
                                    page = 2
                                    searching = false
                                    query = ""
                                    patterns = false
                                    scrolls[2].requestScrollToItem(if (ringing == null) 4 else 5)
                                }) { Text("Open sleep log entry") }
                            }
                        }
                        if (active == null) {
                            CardBox {
                                Text("Nap timer", style = MaterialTheme.typography.titleMedium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    for (minutes in listOf(15, 20, 30, 90)) TextButton({
                                        if (!ctx.allowed()) exact = true else withNotifications {
                                            scope.launch {
                                                val due = now() + minutes * 60000L
                                                val time = clock(due)
                                                try {
                                                    ctx.change(Wake(kotlin.random.Random.nextInt(1, Int.MAX_VALUE),
                                                        time.hour * 60 + time.minute, snooze = due, label = "$minutes min nap"))
                                                    ctx.startForegroundService(Intent(ctx, Tracker::class.java))
                                                } catch (_: SecurityException) { exact = true }
                                            }
                                        }
                                    }) { Text("${minutes}m") }
                                }
                                Text("Starts tracking and sets a one-time alarm.", color = dim)
                            }
                        }
                        CardBox { AudioMonitoringSettings(active != null || sonarBusy) }
                        CardBox { SonarSettings(active != null) }
                        Week(history, goal, stamp)
                        Goals(history, goal, stamp)
                    }
                }
                1 -> {
                    item {
                        Button({ suggested = null; editingId = 0 }, Modifier.fillMaxWidth().height(54.dp)) {
                            Icon(Icons.Rounded.Add, null)
                            Text(" Add alarm")
                        }
                    }
                    item { CalendarAlarms { suggested = it; editingId = 0 } }
                    if (wakes.isEmpty())
                        item {
                            EmptyPanel(Icons.Rounded.Alarm, "No alarms yet", "Choose a wake-up time for one morning or repeat it on selected days.")
                        }
                    items(wakes, key = { it.id }, contentType = { "alarm" }) { wake ->
                        val alarmTime = if (wake.checkAt > 0 || wake.snooze > 0) tick() else stamp
                        CardBox {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).clickable { editingId = wake.id }) {
                                    Text(wake.label, color = lilac)
                                    Text(wake.time.format(timeFormat), fontSize = 38.sp)
                                    Text(repeatText(wake), color = dim)
                                    if (wake.checkAt > 0) {
                                        Text("Wake-up check at ${clock(wake.checkAt).format(timeFormat)}", color = mint)
                                        if (alarmTime >= wake.checkAt) TextButton({
                                            ctx.sendBroadcast(ctx.confirmAwake(wake))
                                        }) { Text("I’m awake") }
                                    }
                                    if (wake.smart) Text("${wake.windowMinutes} min movement window", color = mint)
                                    if (wake.enabled && wake.days != 0 && wake.snooze == 0L)
                                        TextButton({
                                            save(wake.copy(skipUntil = if (wake.skipUntil > stamp) 0 else wake.next(stamp)))
                                        }) { Text(if (wake.skipUntil > stamp) "Undo skip" else "Skip next") }
                                    if (wake.snooze > alarmTime)
                                        Text(
                                            "Snoozed until ${clock(wake.snooze).format(timeFormat)}",
                                            color = mint,
                                        )
                                }
                                Switch(
                                    wake.enabled,
                                    { if (it && wake.fixedAt in 1..now()) editingId = wake.id
                                      else save(wake.copy(enabled = it, snooze = 0, skipUntil = 0)) },
                                    modifier =
                                        Modifier.semantics {
                                            contentDescription =
                                                "Enable ${wake.label} at ${wake.time.format(timeFormat)}"
                                        },
                                )
                            }
                        }
                    }
                }
                3 -> item { CardBox { WindDown() } }
                4 -> {
                    item("settings-search") {
                        OutlinedTextField(settingsQuery, { settingsQuery = it }, Modifier.fillMaxWidth(),
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            placeholder = { Text("Search settings") }, singleLine = true,
                            trailingIcon = { if (settingsQuery.isNotEmpty()) IconButton({ settingsQuery = "" }) {
                                Icon(Icons.Rounded.Close, "Clear settings search")
                            } })
                    }
                    val matches = SettingSection.entries.filter { it.matches(settingsQuery) }
                    if (matches.isEmpty()) item { EmptyPanel(Icons.Rounded.Search, "No settings found", "Try a different search.") }
                    for ((group, sections) in matches.groupBy { it.group }) {
                        item(group, contentType = "section") { SectionLabel(group) }
                        for (section in sections) item(section.name, contentType = section) {
                            when (section) {
                                SettingSection.GOAL -> CardBox {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Emblem(Icons.Rounded.TrackChanges, lilac)
                                        Spacer(Modifier.width(12.dp))
                                        Text("Sleep goal", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                        TextButton({ target = true }) { Text(duration(goal.toLong())) }
                                    }
                                    TextButton({ ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) { Text("Notification settings") }
                                }
                                SettingSection.BEDTIME -> BedtimeOptions(::withNotifications)
                                SettingSection.FILES -> DiaryFiles(history)
                                SettingSection.BACKUPS -> CloudBackupSettings()
                                SettingSection.HEALTH -> HealthSettings(healthStatus)
                                SettingSection.AUTO -> AutoSleepSettings()
                                SettingSection.LUCID -> LucidSettings()
                                SettingSection.HEART -> HeartSettings(activeNight.value != null || sonarBusy)
                                SettingSection.HUE -> HueSettings()
                                SettingSection.EVENTS -> AutomationSettings()
                            }
                        }
                    }
                }
                2 -> {
                    if (searching) item {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                            label = { Text("Notes, tags or YYYY-MM-DD") }, singleLine = true)
                    }
                    if (searching) item { Text("${visible.size} matching entries", color = mint) }
                    item { SleepTrends(visible, maxOf(stamp, remember(visible) { now() }), goal) }
                    if (!searching && history.isNotEmpty()) {
                        item {
                            TextButton({ patterns = !patterns }, Modifier.fillMaxWidth()) {
                                Text(if (patterns) "Hide night patterns" else "Explore night patterns")
                            }
                        }
                        if (patterns) item { Insights(history, goal) }
                    }
                    item {
                        OutlinedButton({ addingNight = true }, Modifier.fillMaxWidth()) {
                            Text("Log sleep manually")
                        }
                    }
                    if (history.isEmpty())
                        item {
                            EmptyPanel(Icons.Rounded.NightsStay, "Your sleep log", "Track a night or log sleep manually to see your history here.")
                        }
                    items(visible, key = { it.start }, contentType = { "night" }) { entry -> DiaryEntry(entry, store, healthAvailable) { editingNight = entry.start } }
                }
            }
        }
    }
    if (dreams) DreamDiary(store) { dreams = false }
    edit?.let { current ->
        AlarmEditor(current, wakes.any { it.id == current.id }, { editingId = null }, ::save) {
            scope.launch {
                ctx.change(current, true)
                editingId = null
            }
        }
    }
    if (exact)
        AlertDialog(
            onDismissRequest = { exact = false },
            title = { Text("Allow alarms") },
            text = { Text("Enable Alarms & reminders for Sleep, then save the alarm again.") },
            confirmButton = {
                TextButton({
                    exact = false
                    ctx.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:${ctx.packageName}"),
                        )
                    )
                }) {
                    Text("Open settings")
                }
            },
        )
    val original = editingNight?.let { start -> history.find { it.start == start } }
    if (addingNight || original != null)
        ManualNight(nights, goal, original, { addingNight = false; editingNight = null }) { entry ->
            scope.launch {
                val saved = if (original == null) store.importNights(listOf(entry)) == 1
                    else store.retime(original.start, entry.start, entry.end) == 1
                if (saved && original != null) clearHealthStages(ctx, original)
                addingNight = false
                editingNight = null
                if (!saved) snack.showSnackbar("The sleep log changed. Check the times and try again.")
            }
        }
    if (target) {
        var m by rememberSaveable { mutableIntStateOf(goal) }
        AlertDialog(
            onDismissRequest = { target = false },
            title = { Text("Sleep goal") },
            text = {
                Column {
                    Text(duration(m.toLong()), fontSize = 28.sp)
                    Slider(
                        m.toFloat(),
                        { m = (it / 15).roundToInt() * 15 },
                        valueRange = 240f..720f,
                        steps = 31,
                    )
                }
            },
            confirmButton = {
                TextButton({
                    scope.launch {
                        ctx.settings.edit { it[goalKey] = m }
                        target = false
                    }
                }) {
                    Text("Save")
                }
            },
        )
    }
}

@Composable
internal fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xff202947), panel)))
            .border(1.dp, Color(0x18c8d4ff), RoundedCornerShape(24.dp)).padding(18.dp),
        content = content,
    )
}

@Composable
private fun Sky(active: Night?, minute: Long, goal: Int, recording: Boolean, sonarBusy: Boolean, click: () -> Unit) {
    val stamp = if (active == null) minute else tick()
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(Color(0xff292954), Color(0xff494983))))
    ) {
        Image(androidx.compose.ui.res.painterResource(R.drawable.lakeside), null, Modifier.matchParentSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.CenterEnd)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x22050c23),
            .57f to Color.Transparent, .82f to Color(0xab070e23), 1f to Color(0xff070e23))))
        Column(Modifier.fillMaxWidth().padding(22.dp)) {
            Text(
                if (active == null && sonarBusy) "Calibrating sonar" else if (active == null) "Local time"
                else if (!recording) "Tracking interrupted"
                else if (!active.sonar && stamp - active.start >= 15000L &&
                    android.os.SystemClock.elapsedRealtime() - Tracker.lastMotionSampleMs >= 15000L)
                    "No motion sensor signal · Check sensor access"
                else "Tracking sleep",
                color = Color(0xffe0dcff),
            )
            Text(
                active?.let { duration(it.minutes(stamp)) } ?: clock(stamp).format(timeFormat),
                fontSize = 52.sp, lineHeight = 60.sp, letterSpacing = (-1.8).sp,
                fontWeight = FontWeight.Light,
            )
            Text("Goal  ·  ${duration(goal.toLong())}", color = Color(0xffe0dcff))
            if (active != null && recording) {
                Box(Modifier.heightIn(min = 96.dp), contentAlignment = Alignment.CenterStart) {
                    MonitorReading(active.start)
                }
            } else Spacer(Modifier.height(96.dp))
            Button(click, Modifier.fillMaxWidth().heightIn(min = 54.dp), colors = ButtonDefaults.buttonColors(containerColor = if (active == null) lilac else dawn, contentColor = night)) {
                Icon(if (active == null && !sonarBusy) Icons.Rounded.Bedtime else Icons.Rounded.Stop, null)
                Text(if (active == null && sonarBusy) "  Cancel calibration" else if (active == null) "  Start sleep" else "  Finish sleep", fontSize = 17.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (active?.sonar ?: monitorPreference("sonar")) "Place the phone beside the bed with its speaker and microphone unobstructed."
                else "Place your phone on the mattress to record movement.",
                color = Color(0xffd2d9ef),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun Week(history: List<Night>, goal: Int, stamp: Long) {
    val today = day(stamp)
    val days = (6L downTo 0).map { today.minusDays(it) }
    val totals = remember(history, today, ZoneId.systemDefault()) {
        val sums = history.groupingBy { day(it.end) }.fold(0L) { sum, entry -> sum + entry.minutes() }
        days.map { sums[it] ?: 0L }
    }
    val logged = totals.filter { it > 0 }
    val max = maxOf(totals.max(), goal.toLong())
    CardBox {
        Text("Last 7 days", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text(
            if (logged.isEmpty()) "No completed nights yet"
            else "Average  ·  ${duration(logged.sum()/logged.size)}",
            color = dim,
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            days.forEachIndexed { i, date ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.width(22.dp)
                            .semantics { contentDescription = "$date · ${duration(totals[i])}" }
                            .height(86.dp)
                            .clip(CircleShape)
                            .background(Color(0xff303451)),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .fillMaxHeight(totals[i].toFloat() / max)
                                .background(Brush.verticalGradient(if (totals[i] >= goal) listOf(mint, Color(0xff448b9c)) else listOf(lilac, Color(0xff7967c8))), CircleShape)
                        )
                    }
                    Text(
                        date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        color = if (date == today) mint else dim,
                    )
                }
            }
        }
    }
}

@Composable
private fun DiaryEntry(entry: Night, store: Store, healthAvailable: Boolean, edit: () -> Unit) {
    val context = LocalContext.current
    var note by rememberSaveable(entry.start) { mutableStateOf(entry.note) }
    var deleting by remember { mutableStateOf(false) }
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    day(entry.end).format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                    color = lilac,
                )
                Text(duration(entry.minutes()), fontSize = 26.sp)
                Text(
                    "${clock(entry.start).format(timeFormat)} – ${clock(entry.end).format(timeFormat)}",
                    color = dim,
                )
            }
            if (entry.movement.isEmpty()) IconButton(edit, enabled = note == entry.note) {
                Icon(Icons.Rounded.Edit, "Edit sleep times")
            }
            IconButton({ deleting = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete night") }
        }
        NightDetails(entry)
        HealthStages(entry, healthAvailable)
        HeartGraph(entry)
        if (entry.importedHeart.isNotEmpty()) {
            key(entry.importedHeart, entry.start, entry.end) {
                val heart by produceState<HeartNight?>(null) {
                    value = withContext(Dispatchers.Default) {
                        heartNight(entry.importedHeart.lineSequence(), entry.end - entry.start)
                    }
                }
                heart?.let { HeartChart(entry, it, "Sleep as Android heart rate") }
            }
            TextButton({ context.app.scope.launch { store.clearImportedHeart(entry.start, entry.end) } }) {
                Text("Remove imported heart rate")
            }
        }
        if (healthAvailable) HealthHeart(entry)
        Review(entry, store)
        NightAudio(entry)
        OutlinedTextField(
            note,
            { note = it },
            Modifier.fillMaxWidth(),
            label = { Text("How did you sleep?") },
            maxLines = 4,
            trailingIcon = {
                if (note != entry.note)
                    IconButton({
                        val text = note
                        context.app.scope.launch { store.note(entry.start, text) }
                    }) {
                        Icon(Icons.Rounded.Check, "Save note")
                    }
            },
        )
    }
    if (deleting)
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this night?") },
            text = { Text("The recording and note will be removed from this phone.") },
            confirmButton = {
                TextButton({ context.app.scope.launch {
                    SleepAudio.awaitFlush()
                    if (withContext(Dispatchers.IO) { SleepAudio.delete(context, entry.start) }) {
                        store.remove(entry.start)
                        clearHealthStages(context, entry)
                        withContext(Dispatchers.IO) { Heart.delete(context, entry.start) }
                    }
                    else android.widget.Toast.makeText(context, "Could not remove sound files. Try again.", android.widget.Toast.LENGTH_LONG).show()
                } }) { Text("Delete") }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
}

private fun repeatText(w: Wake) =
    when (w.days) {
        0 -> if (w.fixedAt == 0L) "Once" else day(w.fixedAt).toString()
        127 -> "Every day"
        31 -> "Weekdays"
        else ->
            (0..6)
                .filter { w.includes(it) }
                .joinToString(" · ") {
                    DayOfWeek.of(it + 1).getDisplayName(TextStyle.SHORT, Locale.getDefault())
                }
    }

@Composable
private fun AlarmEditor(
    initial: Wake,
    exists: Boolean,
    close: () -> Unit,
    save: (Wake) -> Unit,
    remove: () -> Unit,
) {
    var w by rememberSaveable(initial.id) { mutableStateOf(initial) }
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (exists) "Edit alarm" else "New alarm") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton({
                    TimePickerDialog(
                            ctx,
                            { _, h, m ->
                                val at = if (w.fixedAt == 0L) 0L else day(w.fixedAt).atTime(h, m)
                                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                                w = w.copy(minute = h * 60 + m, fixedAt = at)
                            },
                            w.time.hour,
                            w.time.minute,
                            true,
                        )
                        .show()
                }) {
                    Text(w.time.format(timeFormat), fontSize = 42.sp)
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Rounded.Edit, "Change time")
                }
                OutlinedTextField(
                    w.label,
                    { w = w.copy(label = it) },
                    label = { Text("Label") },
                    singleLine = true,
                )
                AlarmDate(w) { w = it }
                Text(repeatText(w), color = mint)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(7) { i ->
                        val selected = w.includes(i)
                        Box(
                            Modifier.weight(1f)
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .background(if (selected) lilac else Color(0xff34394f))
                                .semantics {
                                    contentDescription =
                                        DayOfWeek.of(i + 1)
                                            .getDisplayName(TextStyle.FULL, Locale.getDefault())
                                    this.selected = selected
                                }
                                .clickable { w = w.copy(days = w.days xor (1 shl i), fixedAt = 0, minute = w.time.hour * 60 + w.time.minute) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                DayOfWeek.of(i + 1)
                                    .getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                                color = if (selected) night else Color.White,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Wake on movement", Modifier.weight(1f))
                    Switch(
                        w.smart,
                        { w = w.copy(smart = it) },
                        modifier = Modifier.semantics { contentDescription = "Wake on movement" },
                    )
                }
                Text(
                    "While tracking, movement can trigger this alarm up to ${w.windowMinutes} minutes early.",
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                )
                AlarmOptions(w) { w = it }
                if (exists)
                    TextButton(remove) {
                        Text("Delete alarm", color = MaterialTheme.colorScheme.error)
                    }
            }
        },
        confirmButton = {
            SmileCameraPermission(required = w.challenge && w.puzzle == "Smile") {
                Button({
                    save(
                        w.copy(
                            id =
                                if (w.id == 0) kotlin.random.Random.nextInt(1, Int.MAX_VALUE) else w.id,
                            enabled = true,
                            snooze = 0,
                            skipUntil = 0,
                            snoozeCount = 0,
                            label = w.label.trim().ifBlank { "Wake up" },
                        )
                    )
                }, enabled = (w.fixedAt == 0L || w.fixedAt > now()) && (!w.challenge || !needsPairing(w.puzzle))) {
                    Text("Save alarm")
                }
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT == 26) {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val label by Ringer.ringing.collectAsStateWithLifecycle()
            LaunchedEffect(label) { if (label == null) finish() }
            SleepTheme {
                Column(
                    Modifier.fillMaxSize().background(night).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Rounded.WbSunny,
                        null,
                        tint = Color(0xffffdfad),
                        modifier = Modifier.size(72.dp),
                    )
                    Text(clock(tick()).format(timeFormat), color = Color.White, fontSize = 64.sp)
                    Text(label.orEmpty(), color = lilac, fontSize = 24.sp)
                    Spacer(Modifier.height(24.dp))
                    RingControls()
                }
            }
        }
    }
}

@Composable
private fun ManualNight(nights: List<Night>, goal: Int, original: Night?, close: () -> Unit, save: (Night) -> Unit) {
    val ctx = LocalContext.current
    var end by rememberSaveable { mutableLongStateOf(original?.end ?: (now() / 60000 * 60000)) }
    var start by rememberSaveable { mutableLongStateOf(original?.start ?: (end - goal * 60000L)) }
    val changed = original == null || start != original.start || end != original.end
    val error =
        when {
            start >= end -> "Choose a wake time after bedtime."
            end > now() -> "Wake time must be in the past."
            nights.any { it.start != original?.start && it.start < end && (it.end == 0L || it.end > start) } ->
                "This overlaps an existing recording."
            else -> null
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (original == null) "Log sleep" else "Edit sleep times") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf("Bedtime" to start, "Wake time" to end).forEach { (label, value) ->
                    val date = day(value)
                    val time = clock(value)
                    fun update(d: LocalDate, t: LocalTime) {
                        val stamp =
                            d.atTime(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        if (label == "Bedtime") start = stamp else end = stamp
                    }
                    Text(label, color = dim)
                    Row {
                        TextButton({
                            DatePickerDialog(
                                    ctx,
                                    { _, y, m, d -> update(LocalDate.of(y, m + 1, d), time) },
                                    date.year,
                                    date.monthValue - 1,
                                    date.dayOfMonth,
                                )
                                .show()
                        }) {
                            Text(date.format(DateTimeFormatter.ofPattern("MMM d, yyyy")))
                        }
                        TextButton({
                            TimePickerDialog(
                                    ctx,
                                    { _, h, m -> update(date, LocalTime.of(h, m)) },
                                    time.hour,
                                    time.minute,
                                    true,
                                )
                                .show()
                        }) {
                            Text(time.format(timeFormat))
                        }
                    }
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                else Text(duration((end - start) / 60000), color = mint)
                if (changed && original != null) {
                    Text("Changing the times removes saved sleep stages and imported heart rate for this night.", color = dim)
                }
            }
        },
        confirmButton = {
            Button({ save(Night(start, end)) }, enabled = changed && error == null) { Text("Save night") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
