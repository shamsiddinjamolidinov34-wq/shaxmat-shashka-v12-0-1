package uz.shaxmat.accessible

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.random.Random

class ShashkaActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val engine = ShashkaEngine()
    private lateinit var layoutSetup: ScrollView
    private lateinit var layoutGame: ScrollView
    private lateinit var boardView: ShashkaBoardView
    private lateinit var tvStatus: TextView
    private lateinit var tvWhiteClock: TextView
    private lateinit var tvBlackClock: TextView
    private lateinit var tvOnlineStatus: TextView

    private lateinit var btnModeBot: Button
    private lateinit var btnModeTwo: Button
    private lateinit var btnModeOnline: Button
    private lateinit var btnColorWhite: Button
    private lateinit var btnColorBlack: Button
    private lateinit var btnColorRandom: Button
    private lateinit var btnCreateRoom: Button
    private lateinit var btnJoinRoom: Button
    private lateinit var btnStartShashka: Button
    private lateinit var btnMic: Button

    private var tts: TextToSpeech? = null
    private var ttsEnabled = true
    private var toneGen: ToneGenerator? = null

    private var selectedMode = "bot" // "bot", "two", "online"
    private var selectedColorChoice = "white" // "white", "black", "random"
    private var playerSide = ShashkaEngine.WHITE
    private var gameOver = false
    private var aiThinking = false

    private var clockEnabled = true
    private var clockSoundEnabled = true
    private var whiteTime = 600
    private var blackTime = 600
    private var incrementEnabled = false
    private var incrementSeconds = 5
    private var incrementStartMove = 1
    private var whiteMoves = 0
    private var blackMoves = 0

    // Chain capture state for human turn
    private var activeTurnSequences: List<ShashkaSequence> = emptyList()
    private var chainSteps = mutableListOf<ShashkaStep>()
    private var chainCaptures = mutableListOf<SquareCoord>()
    private var turnStartWasMan = false
    private var chainInProgress = false

    private val handler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!clockEnabled || gameOver) return
            if (engine.turn == ShashkaEngine.WHITE) {
                whiteTime = (whiteTime - 1).coerceAtLeast(0)
                if (clockSoundEnabled && (selectedMode == "two" || playerSide == ShashkaEngine.WHITE) && !aiThinking && whiteTime > 0) {
                    SoundEffects.playClockTick()
                }
                if (whiteTime == 0) {
                    finishByResult("black_win", "Oqlarning vaqti tugadi!")
                    return
                }
            } else {
                blackTime = (blackTime - 1).coerceAtLeast(0)
                if (clockSoundEnabled && (selectedMode == "two" || playerSide == ShashkaEngine.BLACK) && !aiThinking && blackTime > 0) {
                    SoundEffects.playClockTick()
                }
                if (blackTime == 0) {
                    finishByResult("white_win", "Qoralarning vaqti tugadi!")
                    return
                }
            }
            updateClocksUI()
            handler.postDelayed(this, 1000)
        }
    }

    private lateinit var onlineClient: OnlineClient

    companion object {
        private const val REQ_VOICE = 301
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_shashka)
        SoundEffects.init(this)
        tts = TextToSpeech(this, this)
        toneGen = try { ToneGenerator(AudioManager.STREAM_MUSIC, 80) } catch (_: Exception) { null }

        layoutSetup = findViewById(R.id.layoutShashkaSetup)
        layoutGame = findViewById(R.id.layoutShashkaGame)
        boardView = findViewById(R.id.shashkaBoardView)
        tvStatus = findViewById(R.id.tvShashkaStatus)
        tvWhiteClock = findViewById(R.id.tvShashkaWhiteClock)
        tvBlackClock = findViewById(R.id.tvShashkaBlackClock)
        tvOnlineStatus = findViewById(R.id.tvShashkaOnlineStatus)

        btnModeBot = findViewById(R.id.btnModeBot)
        btnModeTwo = findViewById(R.id.btnModeTwo)
        btnModeOnline = findViewById(R.id.btnModeOnline)
        btnColorWhite = findViewById(R.id.btnColorWhite)
        btnColorBlack = findViewById(R.id.btnColorBlack)
        btnColorRandom = findViewById(R.id.btnColorRandom)
        btnCreateRoom = findViewById(R.id.btnShashkaCreateRoom)
        btnJoinRoom = findViewById(R.id.btnShashkaJoinRoom)
        btnStartShashka = findViewById(R.id.btnStartShashka)
        btnMic = findViewById(R.id.btnShashkaMic)

        boardView.engine = engine

        setupSpinners()
        setupOnlineClient()
        setupListeners()
        updateModeButtonsUI()
        updateColorButtonsUI()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val uz = Locale("uz", "UZ")
            val res = tts?.setLanguage(uz)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
        }
    }

    private fun speak(text: String) {
        boardView.announceForAccessibility(text)
        if (ttsEnabled) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shashka_${System.currentTimeMillis()}")
        }
    }

    private fun playRejectSignal() {
        try { toneGen?.startTone(ToneGenerator.TONE_PROP_NACK, 180) } catch (_: Exception) {}
    }

    private fun vibrateShort() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(130, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(130)
                }
            }
        } catch (_: Exception) {}
    }

    private fun formatTimeSpoken(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return when {
            m > 0 && s > 0 -> "$m daqiqa $s soniya"
            m > 0 -> "$m daqiqa"
            else -> "$s soniya"
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && layoutGame.visibility == View.VISIBLE) {
            if (event?.repeatCount == 0) event.startTracking()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && layoutGame.visibility == View.VISIBLE) {
            vibrateShort()
            if (!clockEnabled) {
                speak("Vaqt cheklanmagan.")
            } else {
                val myTime = if (playerSide == ShashkaEngine.WHITE) whiteTime else blackTime
                val oppTime = if (playerSide == ShashkaEngine.WHITE) blackTime else whiteTime
                speak("Sizning vaqtingiz: ${formatTimeSpoken(myTime)}. Raqibingiz vaqti: ${formatTimeSpoken(oppTime)}.")
            }
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun setupSpinners() {
        val spinnerTheme: Spinner = findViewById(R.id.spinnerShashkaTheme)
        spinnerTheme.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Yuqori kontrast (Oq / Qora)", "Sariq / Qora (zaif ko'ruvchilar uchun)", "Zumrad / Krem (ko'zni asrovchi)")
        )
        spinnerTheme.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                boardView.theme = when (pos) {
                    1 -> BoardTheme.HIGH_CONTRAST_DARK
                    2 -> BoardTheme.HIGH_CONTRAST_LIGHT
                    else -> BoardTheme.CLASSIC
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val spinnerUnit: Spinner = findViewById(R.id.spinnerShashkaIncUnit)
        spinnerUnit.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Sekund", "Daqiqa"))
    }

    private fun updateModeButtonsUI() {
        btnModeBot.text = "🤖 Bot bilan o'ynash — " + if (selectedMode == "bot") "Yoqilgan" else "O'chiq"
        btnModeTwo.text = "👥 Ikki kishi bitta telefonda — " + if (selectedMode == "two") "Yoqilgan" else "O'chiq"
        btnModeOnline.text = "🌐 Onlayn o'ynash — " + if (selectedMode == "online") "Yoqilgan" else "O'chiq"

        btnModeBot.setBackgroundColor(if (selectedMode == "bot") 0xFF0F766E.toInt() else 0xFF262A33.toInt())
        btnModeTwo.setBackgroundColor(if (selectedMode == "two") 0xFF0F766E.toInt() else 0xFF262A33.toInt())
        btnModeOnline.setBackgroundColor(if (selectedMode == "online") 0xFF0F766E.toInt() else 0xFF262A33.toInt())

        findViewById<LinearLayout>(R.id.layoutShashkaColorSection).visibility = if (selectedMode == "bot") View.VISIBLE else View.GONE
        findViewById<LinearLayout>(R.id.layoutShashkaOnlineLobby).visibility = if (selectedMode == "online") View.VISIBLE else View.GONE
        btnStartShashka.visibility = if (selectedMode == "online") View.GONE else View.VISIBLE
    }

    private fun updateColorButtonsUI() {
        btnColorWhite.text = "⬜ Oq donalar — " + if (selectedColorChoice == "white") "Tanlangan" else "Tanlanmagan"
        btnColorBlack.text = "⬛ Qora donalar — " + if (selectedColorChoice == "black") "Tanlangan" else "Tanlanmagan"
        btnColorRandom.text = "🎲 Tasodifiy — " + if (selectedColorChoice == "random") "Tanlangan" else "Tanlanmagan"

        btnColorWhite.setBackgroundColor(if (selectedColorChoice == "white") 0xFF1D4ED8.toInt() else 0xFF262A33.toInt())
        btnColorBlack.setBackgroundColor(if (selectedColorChoice == "black") 0xFF1D4ED8.toInt() else 0xFF262A33.toInt())
        btnColorRandom.setBackgroundColor(if (selectedColorChoice == "random") 0xFF1D4ED8.toInt() else 0xFF262A33.toInt())
    }

    private fun setupOnlineClient() {
        onlineClient = OnlineClient(
            onConnectionChanged = { connected, err ->
                runOnUiThread {
                    btnCreateRoom.isEnabled = connected
                    btnJoinRoom.isEnabled = connected
                    tvOnlineStatus.text = if (connected) "Serverga ulandi!" else ("Ulanmagan" + (err?.let { ": $it" } ?: ""))
                    updateMicButton()
                }
            },
            onRoomCreated = { code ->
                runOnUiThread {
                    tvOnlineStatus.text = "Xona yaratildi: $code. Raqib kutilmoqda..."
                    speak("Xona yaratildi. Kod: ${code.toCharArray().joinToString(" ")}")
                }
            },
            onGameStart = { _, color, tc ->
                runOnUiThread {
                    startOnlineShashkaGame(if (color == ChessEngine.WHITE) ShashkaEngine.WHITE else ShashkaEngine.BLACK, tc)
                }
            },
            onOpponentMove = { _, _, _, _, _ -> },
            onOpponentResigned = {
                runOnUiThread {
                    finishByResult(if (playerSide == ShashkaEngine.WHITE) "white_win" else "black_win", "Raqib taslim bo'ldi!")
                }
            },
            onOpponentDisconnected = {
                runOnUiThread {
                    finishByResult(if (playerSide == ShashkaEngine.WHITE) "white_win" else "black_win", "Raqib aloqadan uzildi!")
                }
            },
            onError = { msg ->
                runOnUiThread {
                    tvOnlineStatus.text = "Xato: $msg"
                    speak("Xato: $msg")
                }
            },
            onCustomOpponentMove = { jsonStr ->
                runOnUiThread { applyRemoteMoveJson(jsonStr) }
            }
        )
    }

    private fun setupListeners() {
        findViewById<Button>(R.id.btnShashkaBackToLauncher).setOnClickListener { finish() }

        btnModeBot.setOnClickListener {
            selectedMode = "bot"
            updateModeButtonsUI()
            speak("Bot bilan o'ynash yoqildi.")
        }
        btnModeTwo.setOnClickListener {
            selectedMode = "two"
            updateModeButtonsUI()
            speak("Ikki kishi bitta telefonda rejimi yoqildi.")
        }
        btnModeOnline.setOnClickListener {
            selectedMode = "online"
            updateModeButtonsUI()
            speak("Onlayn o'ynash yoqildi.")
        }

        btnColorWhite.setOnClickListener {
            selectedColorChoice = "white"
            updateColorButtonsUI()
            speak("Oq donalar tanlandi.")
        }
        btnColorBlack.setOnClickListener {
            selectedColorChoice = "black"
            updateColorButtonsUI()
            speak("Qora donalar tanlandi.")
        }
        btnColorRandom.setOnClickListener {
            selectedColorChoice = "random"
            updateColorButtonsUI()
            speak("Tasodifiy rang tanlandi.")
        }

        findViewById<CheckBox>(R.id.cbShashkaIncEnabled).setOnCheckedChangeListener { _, checked ->
            findViewById<LinearLayout>(R.id.layoutShashkaIncParams).visibility = if (checked) View.VISIBLE else View.GONE
        }

        btnStartShashka.setOnClickListener { startLocalOrTwoGame() }

        findViewById<Button>(R.id.btnShashkaConnect).setOnClickListener {
            val url = findViewById<EditText>(R.id.etShashkaServerUrl).text.toString().trim()
            tvOnlineStatus.text = "Ulanmoqda..."
            onlineClient.connect(url)
        }
        btnCreateRoom.setOnClickListener { onlineClient.createRoom(readTimeConfig()) }
        btnJoinRoom.setOnClickListener {
            val code = findViewById<EditText>(R.id.etShashkaRoomCode).text.toString().trim()
            if (code.isNotEmpty()) onlineClient.joinRoom(code)
        }

        findViewById<CheckBox>(R.id.cbShashkaTts).setOnCheckedChangeListener { _, checked ->
            ttsEnabled = checked
            if (checked) speak("Ovozli o'qish sintezatori yoqildi")
            else boardView.announceForAccessibility("Ovozli o'qish sintezatori o'chirildi")
        }

        findViewById<CheckBox>(R.id.cbShashkaClockSound).setOnCheckedChangeListener { _, checked ->
            clockSoundEnabled = checked
            speak(if (checked) "Soat ovozi yoqildi" else "Soat ovozi o'chirildi")
        }

        btnMic.setOnClickListener { handleMicClick() }

        findViewById<Button>(R.id.btnShashkaVoice).setOnClickListener {
            try {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uz-UZ")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Yurishni ayting (masalan: a3 b4)")
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_VOICE)
            } catch (_: Exception) {
                speak("Telefonda ovozli kiritish xizmati topilmadi.")
            }
        }

        findViewById<Button>(R.id.btnShashkaFlip).setOnClickListener {
            boardView.flipped = !boardView.flipped
            boardView.refreshBoard()
            speak("Doska aylantirildi")
        }

        findViewById<Button>(R.id.btnShashkaSettings).setOnClickListener {
            handler.removeCallbacks(timerRunnable)
            layoutGame.visibility = View.GONE
            layoutSetup.visibility = View.VISIBLE
            speak("Shashka sozlamalari")
        }

        findViewById<Button>(R.id.btnShashkaSubmitMove).setOnClickListener {
            val et = findViewById<EditText>(R.id.etShashkaMoveInput)
            val txt = et.text.toString().trim()
            if (txt.isNotEmpty() && parseAndExecuteMoveText(txt)) {
                et.setText("")
            }
        }

        boardView.onSquareClicked = { r, c -> handleSquareClick(r, c) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == Activity.RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: ""
            if (spoken.isNotEmpty()) {
                findViewById<EditText>(R.id.etShashkaMoveInput).setText(spoken)
                parseAndExecuteMoveText(spoken)
            }
        }
    }

    private fun handleMicClick() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 103)
            return
        }
        val active = onlineClient.toggleMic()
        updateMicButton()
        speak(if (active) "Mikrofon yoqildi" else "Mikrofon o'chirildi")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 103 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            onlineClient.toggleMic()
            updateMicButton()
            speak("Mikrofon yoqildi")
        }
    }

    private fun updateMicButton() {
        val enabled = selectedMode == "online" && onlineClient.connected && onlineClient.roomId != null
        btnMic.isEnabled = enabled
        btnMic.text = if (onlineClient.micActive) "🎤 Mikrofon: Yoniq" else "🎤 Mikrofon"
    }

    private fun readTimeConfig(): TimeConfig {
        val m = findViewById<EditText>(R.id.etShashkaMinutes).text.toString().toIntOrNull() ?: 10
        val s = findViewById<EditText>(R.id.etShashkaSeconds).text.toString().toIntOrNull() ?: 0
        val total = (m * 60 + s).coerceAtLeast(10)
        val cOn = findViewById<CheckBox>(R.id.cbShashkaClockEnabled).isChecked
        val iOn = findViewById<CheckBox>(R.id.cbShashkaIncEnabled).isChecked
        val incVal = findViewById<EditText>(R.id.etShashkaIncValue).text.toString().toIntOrNull() ?: 0
        val unitPos = findViewById<Spinner>(R.id.spinnerShashkaIncUnit).selectedItemPosition
        val incSec = if (iOn) (if (unitPos == 1) incVal * 60 else incVal) else 0
        val startMove = (findViewById<EditText>(R.id.etShashkaIncStart).text.toString().toIntOrNull() ?: 1).coerceAtLeast(1)
        return TimeConfig(cOn, total, iOn && incSec > 0, incSec, startMove)
    }

    private fun applyTimeConfig(tc: TimeConfig) {
        clockEnabled = tc.clockEnabled
        whiteTime = tc.initialSeconds
        blackTime = tc.initialSeconds
        incrementEnabled = tc.incrementEnabled
        incrementSeconds = tc.incrementSeconds
        incrementStartMove = tc.incrementStartMove
        whiteMoves = 0
        blackMoves = 0
        updateClocksUI()
    }

    private fun startLocalOrTwoGame() {
        handler.removeCallbacks(timerRunnable)
        engine.reset()
        playerSide = when (selectedColorChoice) {
            "black" -> ShashkaEngine.BLACK
            "random" -> if (Random.nextBoolean()) ShashkaEngine.WHITE else ShashkaEngine.BLACK
            else -> ShashkaEngine.WHITE
        }
        resetGameplayUI()
        applyTimeConfig(readTimeConfig())
        layoutSetup.visibility = View.GONE
        layoutGame.visibility = View.VISIBLE
        if (clockEnabled) handler.postDelayed(timerRunnable, 1000)

        if (selectedMode == "bot") {
            val sideName = if (playerSide == ShashkaEngine.WHITE) "oq" else "qora"
            val intro = "Siz $sideName donalarda o'ynayapsiz. Rangni o'zgartirish uchun sozlamalar menyusiga kiring."
            speak(intro)
            if (engine.turn != playerSide) {
                triggerBotMove()
            }
        } else {
            speak("Ikki kishilik shashka o'yini boshlandi. Oqlar yuradi.")
        }
    }

    private fun startOnlineShashkaGame(side: Char, tc: TimeConfig?) {
        handler.removeCallbacks(timerRunnable)
        engine.reset()
        playerSide = side
        resetGameplayUI()
        if (tc != null) applyTimeConfig(tc)
        layoutSetup.visibility = View.GONE
        layoutGame.visibility = View.VISIBLE
        updateMicButton()
        if (clockEnabled) handler.postDelayed(timerRunnable, 1000)

        val sideName = if (playerSide == ShashkaEngine.WHITE) "oq" else "qora"
        speak("Onlayn shashka boshlandi. Siz $sideName donalarda o'ynaysiz.")
    }

    private fun resetGameplayUI() {
        gameOver = false
        aiThinking = false
        chainInProgress = false
        chainSteps.clear()
        chainCaptures.clear()
        activeTurnSequences = engine.generateTurnSequences()
        boardView.flipped = (selectedMode != "two" && playerSide == ShashkaEngine.BLACK)
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()
        boardView.lastMoveFrom = null
        boardView.lastMoveTo = null
        boardView.refreshBoard()
        updateStatusUI()
        updateMicButton()
    }

    private fun isHumanTurn(): Boolean =
        !gameOver && !aiThinking && (selectedMode == "two" || engine.turn == playerSide)

    private fun handleSquareClick(r: Int, c: Int) {
        if (!isHumanTurn()) {
            playRejectSignal()
            speak("Hozir sizning navbatingiz emas.")
            return
        }

        // If a piece is already selected, check if clicked square is a legal destination
        if (boardView.selectedSq != null) {
            val matchingSeqs = activeTurnSequences.filter { seq ->
                val st = seq.steps.firstOrNull() ?: return@filter false
                st.to.r == r && st.to.c == c
            }
            if (matchingSeqs.isNotEmpty()) {
                executeHumanStep(matchingSeqs.first().steps.first(), matchingSeqs)
                return
            }
            if (chainInProgress) {
                playRejectSignal()
                speak("Urish zanjirini davom ettirishingiz shart.")
                return
            }
        }

        // Selecting a piece
        val piece = engine.board[r][c]
        if (piece != null && piece.side == engine.turn) {
            val pieceSeqs = engine.generateTurnSequences().filter { seq ->
                val st = seq.steps.firstOrNull() ?: return@filter false
                st.from.r == r && st.from.c == c
            }
            if (pieceSeqs.isEmpty()) {
                // Explicit alert + rejection tone when piece cannot move!
                playRejectSignal()
                val msg = if (engine.hasForcedCapture()) {
                    "Kechirasiz, bu donani yura olmaysiz. Majburiy urish bor."
                } else {
                    "Kechirasiz, bu donani yura olmaysiz."
                }
                tvStatus.text = msg
                speak(msg)
                return
            }

            boardView.selectedSq = SquareCoord(r, c)
            activeTurnSequences = pieceSeqs
            boardView.legalTargets = pieceSeqs.map { it.steps.first() }.distinctBy { it.to }
            turnStartWasMan = !piece.king
            boardView.refreshBoard()

            val sq = ShashkaEngine.coordsToSquare(r, c)
            val pName = if (piece.king) "damka" else "oddiy dona"
            speak("${sq[0]} ${sq[1]}, $pName tanlandi. ${boardView.legalTargets.size} ta yurish mumkin.")
            return
        }

        // Tapping empty/opponent square when nothing is selected or invalid target
        if (boardView.selectedSq != null) {
            boardView.selectedSq = null
            boardView.legalTargets = emptyList()
            boardView.refreshBoard()
            speak("Tanlov bekor qilindi.")
        } else {
            playRejectSignal()
            speak("Kechirasiz, bu katakdan yura olmaysiz.")
        }
    }

    private fun executeHumanStep(step: ShashkaStep, matchingSeqs: List<ShashkaSequence>) {
        engine.applyStepOnMainBoard(step)
        chainSteps.add(step)
        if (step.captured != null) {
            chainCaptures.add(step.captured)
            SoundEffects.playWoodCapture()
        } else {
            SoundEffects.playWoodMove()
        }

        boardView.lastMoveFrom = step.from
        boardView.lastMoveTo = step.to

        val nextSeqs = matchingSeqs.mapNotNull { seq ->
            if (seq.steps.size > 1) ShashkaSequence(seq.steps.drop(1), seq.captures) else null
        }

        val fromSq = ShashkaEngine.coordsToSquare(step.from.r, step.from.c)
        val toSq = ShashkaEngine.coordsToSquare(step.to.r, step.to.c)

        if (nextSeqs.isNotEmpty()) {
            chainInProgress = true
            boardView.selectedSq = step.to
            activeTurnSequences = nextSeqs
            boardView.legalTargets = nextSeqs.map { it.steps.first() }.distinctBy { it.to }
            boardView.refreshBoard()
            speak("${fromSq[0]} ${fromSq[1]} dan ${toSq[0]} ${toSq[1]} ga urdi. Urishni davom ettiring.")
            return
        }

        // Turn complete
        val movedSide = engine.turn
        engine.finishTurn(chainCaptures.toList(), turnStartWasMan)
        if (selectedMode == "online") {
            sendOnlineMove(chainSteps)
        }
        onTurnFinished(movedSide, "${fromSq[0]} ${fromSq[1]} dan ${toSq[0]} ${toSq[1]} ga yurdi")
    }

    private fun onTurnFinished(movedSide: Char, moveSpeech: String) {
        chainInProgress = false
        chainSteps.clear()
        chainCaptures.clear()
        boardView.selectedSq = null
        boardView.legalTargets = emptyList()

        if (clockEnabled && incrementEnabled && incrementSeconds > 0) {
            if (movedSide == ShashkaEngine.WHITE) {
                whiteMoves++
                if (whiteMoves >= incrementStartMove) whiteTime += incrementSeconds
            } else {
                blackMoves++
                if (blackMoves >= incrementStartMove) blackTime += incrementSeconds
            }
            updateClocksUI()
        }

        activeTurnSequences = engine.generateTurnSequences()
        boardView.refreshBoard()
        updateStatusUI()

        val result = engine.getGameResult()
        if (result != null) {
            finishByResult(result, moveSpeech)
            return
        }

        speak(moveSpeech)
        if (selectedMode == "bot" && engine.turn != playerSide) {
            triggerBotMove()
        }
    }

    private fun triggerBotMove() {
        aiThinking = true
        updateStatusUI()
        thread {
            val seq = ShashkaAI.chooseBestMove(engine, engine.turn)
            runOnUiThread {
                aiThinking = false
                if (gameOver || seq == null) return@runOnUiThread
                val wasMan = engine.board[seq.steps.first().from.r][seq.steps.first().from.c]?.king == false
                for (step in seq.steps) {
                    engine.applyStepOnMainBoard(step)
                    boardView.lastMoveFrom = step.from
                    boardView.lastMoveTo = step.to
                }
                if (seq.captures.isNotEmpty()) SoundEffects.playWoodCapture() else SoundEffects.playWoodMove()
                val botSide = engine.turn
                engine.finishTurn(seq.captures, wasMan)
                val f = ShashkaEngine.coordsToSquare(seq.steps.first().from.r, seq.steps.first().from.c)
                val t = ShashkaEngine.coordsToSquare(seq.steps.last().to.r, seq.steps.last().to.c)
                onTurnFinished(botSide, "Raqib ${f[0]} ${f[1]} dan ${t[0]} ${t[1]} ga yurdi")
            }
        }
    }

    private fun sendOnlineMove(steps: List<ShashkaStep>) {
        val arr = JSONArray()
        for (st in steps) {
            arr.put(JSONObject().apply {
                put("fr", st.from.r); put("fc", st.from.c)
                put("tr", st.to.r); put("tc", st.to.c)
                if (st.captured != null) {
                    put("cr", st.captured.r); put("cc", st.captured.c)
                }
                put("pr", st.promotes)
            })
        }
        onlineClient.sendCustomMove(arr.toString())
    }

    private fun applyRemoteMoveJson(jsonStr: String) {
        if (gameOver) return
        val arr = try { JSONArray(jsonStr) } catch (_: Exception) { return }
        if (arr.length() == 0) return
        val steps = mutableListOf<ShashkaStep>()
        val caps = mutableListOf<SquareCoord>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val cap = if (o.has("cr")) SquareCoord(o.getInt("cr"), o.getInt("cc")) else null
            if (cap != null) caps.add(cap)
            steps.add(ShashkaStep(SquareCoord(o.getInt("fr"), o.getInt("fc")), SquareCoord(o.getInt("tr"), o.getInt("tc")), cap, o.optBoolean("pr", false)))
        }
        val wasMan = engine.board[steps.first().from.r][steps.first().from.c]?.king == false
        for (st in steps) {
            engine.applyStepOnMainBoard(st)
            boardView.lastMoveFrom = st.from
            boardView.lastMoveTo = st.to
        }
        if (caps.isNotEmpty()) SoundEffects.playWoodCapture() else SoundEffects.playWoodMove()
        val oppSide = engine.turn
        engine.finishTurn(caps, wasMan)
        val f = ShashkaEngine.coordsToSquare(steps.first().from.r, steps.first().from.c)
        val t = ShashkaEngine.coordsToSquare(steps.last().to.r, steps.last().to.c)
        onTurnFinished(oppSide, "Raqib ${f[0]} ${f[1]} dan ${t[0]} ${t[1]} ga yurdi")
    }

    private fun parseAndExecuteMoveText(raw: String): Boolean {
        if (!isHumanTurn()) {
            playRejectSignal()
            speak("Hozir sizning navbatingiz emas.")
            return false
        }
        val tokens = raw.lowercase(Locale.US).replace(Regex("[^a-h1-8]"), " ").trim().split(Regex("\\s+"))
        val coords = mutableListOf<SquareCoord>()
        for (tok in tokens) {
            if (tok.length == 2) ShashkaEngine.squareToCoords(tok)?.let { coords.add(it) }
            else if (tok.length == 4) {
                ShashkaEngine.squareToCoords(tok.substring(0, 2))?.let { coords.add(it) }
                ShashkaEngine.squareToCoords(tok.substring(2, 4))?.let { coords.add(it) }
            }
        }
        if (coords.size < 2) {
            playRejectSignal()
            speak("Yurish tushunilmadi.")
            return false
        }
        val from = coords[0]; val to = coords[1]
        val list = if (chainInProgress) activeTurnSequences else engine.generateTurnSequences()
        val matching = list.filter { seq ->
            val s = seq.steps.firstOrNull() ?: return@filter false
            s.from == from && s.to == to
        }
        if (matching.isEmpty()) {
            playRejectSignal()
            speak("Kechirasiz, bu yurish qoidalarga to'g'ri kelmaydi.")
            return false
        }
        if (!chainInProgress) {
            turnStartWasMan = engine.board[from.r][from.c]?.king == false
        }
        executeHumanStep(matching.first().steps.first(), matching)
        return true
    }

    private fun finishByResult(result: String, prefix: String = "") {
        gameOver = true
        handler.removeCallbacks(timerRunnable)
        val msg = when (result) {
            "draw" -> "O'yin durang bilan yakunlandi!"
            "white_win" -> when {
                selectedMode == "two" -> "Oqlar g'olib bo'ldi!"
                playerSide == ShashkaEngine.WHITE -> "Tabriklaymiz, siz g'olib bo'ldingiz!"
                else -> "Afsus, siz mag'lub bo'ldingiz."
            }
            "black_win" -> when {
                selectedMode == "two" -> "Qoralar g'olib bo'ldi!"
                playerSide == ShashkaEngine.BLACK -> "Tabriklaymiz, siz g'olib bo'ldingiz!"
                else -> "Afsus, siz mag'lub bo'ldingiz."
            }
            else -> "O'yin tugadi."
        }
        val full = if (prefix.isNotEmpty()) "$prefix. $msg" else msg
        tvStatus.text = msg
        speak(full)
    }

    private fun formatTime(sec: Int): String = "%02d:%02d".format(sec / 60, sec % 60)

    private fun updateClocksUI() {
        if (!clockEnabled) {
            tvWhiteClock.text = "⬜ Oq: ∞"
            tvBlackClock.text = "⬛ Qora: ∞"
        } else {
            tvWhiteClock.text = "⬜ Oq: ${formatTime(whiteTime)}"
            tvBlackClock.text = "⬛ Qora: ${formatTime(blackTime)}"
            tvWhiteClock.setBackgroundColor(if (engine.turn == ShashkaEngine.WHITE && !gameOver) 0xFF1E3A8A.toInt() else 0xFF232730.toInt())
            tvBlackClock.setBackgroundColor(if (engine.turn == ShashkaEngine.BLACK && !gameOver) 0xFF1E3A8A.toInt() else 0xFF232730.toInt())
        }
    }

    private fun updateStatusUI() {
        if (gameOver) return
        tvStatus.text = when {
            aiThinking -> "Bot o'ylamoqda..."
            engine.turn == ShashkaEngine.WHITE -> "Navbat: OQLAR"
            else -> "Navbat: QORALAR"
        }
        updateClocksUI()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerRunnable)
        tts?.shutdown()
        toneGen?.release()
        onlineClient.disconnect()
        super.onDestroy()
    }
}
