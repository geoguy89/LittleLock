package com.littlelock.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.littlelock.app.databinding.ActivityPinLockBinding

/**
 * The parent PIN pad.
 *  - [MODE_ENTER]: checks the PIN, then opens what [EXTRA_NEXT] names (parent settings by default). Wrong PINs lock
 *    the pad for longer each time, and during a lock it turns off after a few (see [PinGuard]).
 *  - [MODE_SET]: the parent types a new PIN twice. Used on first run and from parent settings ("Change PIN").
 *  - With [EXTRA_PROFILE]: the same two modes for one child's own PIN - [MODE_ENTER] signs that child in, [MODE_SET] (parent
 *    only) chooses it. A child's PIN is never the parent's PIN, and never another child's.
 */
class PinLockActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_NEXT = "next"

        /** The id of the child profile whose PIN this is (see [Profiles]); without it the pad is the parent's. */
        const val EXTRA_PROFILE = "profile"
        const val MODE_ENTER = "enter"
        const val MODE_SET = "set"
        const val NEXT_SETTINGS = "settings"
        const val NEXT_NONE = "none"

        /** Return RESULT_OK to whoever asked, without signing the parent in or opening anything. */
        const val NEXT_RESULT = "result"
    }

    private lateinit var binding: ActivityPinLockBinding
    private var digits: List<android.widget.Button> = emptyList()
    private var keys: List<Int> = (0..9).toList()    // the number on each key: in order, or shuffled when the parent chose that
    private var enteredPin = ""
    private var mode = MODE_ENTER
    private var next = NEXT_SETTINGS
    private var firstEntry: String? = null // set mode: the PIN typed the first time
    private var profile: Profile? = null       // a child's PIN pad

    override fun onCreate(savedInstanceState: Bundle?) {
        Accent.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPinLockBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarInsets()

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_ENTER
        next = intent.getStringExtra(EXTRA_NEXT) ?: NEXT_SETTINGS
        profile = intent.getStringExtra(EXTRA_PROFILE)?.let { Profiles.get(this, it) }
        if (intent.hasExtra(EXTRA_PROFILE) && profile == null) {
            finish()
            return
        }
        // changing the PIN needs the parent to be signed in already; a first-run set doesn't
        if (mode == MODE_SET && (profile != null || Preferences.isPinSet(this)) && !ParentSession.isUnlocked()) {
            if (profile != null) {
                finish()
                return
            }
            mode = MODE_ENTER
        }

        digits = listOf(binding.btn0, binding.btn1, binding.btn2, binding.btn3, binding.btn4,
            binding.btn5, binding.btn6, binding.btn7, binding.btn8, binding.btn9)
        digits.forEachIndexed { i, button -> button.setOnClickListener { enterDigit(keys[i].toString()) } }
        placeKeys()
        if (mode == MODE_ENTER) blockedText()?.let { showError(it) }
        binding.btnClear.setOnClickListener { deleteDigit() }
        updatePinDisplay()
    }

    fun enterDigit(digit: String) {
        if (mode == MODE_ENTER) {
            blockedText()?.let {
                enteredPin = ""
                updatePinDisplay()
                showError(it)
                return
            }
        }
        if (enteredPin.length < PinHasher.PIN_LENGTH) {
            enteredPin += digit
            updatePinDisplay()
            if (enteredPin.length == PinHasher.PIN_LENGTH) {
                confirmPin()
            }
        }
    }

    private fun deleteDigit() {
        if (enteredPin.isNotEmpty()) {
            enteredPin = enteredPin.dropLast(1)
            updatePinDisplay()
        }
    }

    private fun updatePinDisplay() {
        val dots = listOf<ImageView>(binding.ivDot1, binding.ivDot2, binding.ivDot3, binding.ivDot4)
        dots.forEachIndexed { i, dot -> dot.alpha = if (i < enteredPin.length) 1.0f else 0.3f }
        val child = profile
        if (child != null) {
            val who = child.name.ifEmpty { getString(R.string.profile_unnamed) }
            binding.tvPinTitle.text = when {
                mode == MODE_SET && firstEntry != null -> getString(R.string.pin_confirm_title)
                mode == MODE_SET -> getString(R.string.pin_child_set_title, who)
                else -> getString(R.string.pin_child_enter_title, who)
            }
            return
        }
        binding.tvPinTitle.setText(
            when {
                mode == MODE_SET && firstEntry != null -> R.string.pin_confirm_title
                mode == MODE_SET -> R.string.pin_set_title
                else -> R.string.pin_enter_title
            }
        )
    }

    private fun confirmPin() {
        val pin = enteredPin
        enteredPin = ""
        when (mode) {
            MODE_SET -> {
                val first = firstEntry
                if (first == null) {
                    firstEntry = pin
                } else if (first == pin) {
                    val child = profile
                    if (child != null) {
                        val check = Profiles.setPin(this, child.id, pin)
                        if (check == Profiles.PinCheck.OK) {
                            Toast.makeText(this, R.string.pin_set_success, Toast.LENGTH_SHORT).show()
                            finish()
                            return
                        }
                        firstEntry = null
                        showError(getString(if (check == Profiles.PinCheck.SAME_AS_PARENT) R.string.pin_same_as_parent else R.string.pin_same_as_child))
                    } else if (Profiles.isChildPin(this, pin)) {
                        firstEntry = null
                        showError(getString(R.string.pin_same_as_child_parent))
                    } else {
                        Preferences.setPin(this, pin)
                        ParentSession.unlock()
                        Toast.makeText(this, R.string.pin_set_success, Toast.LENGTH_SHORT).show()
                        done()
                        return
                    }
                } else {
                    firstEntry = null
                    showError(getString(R.string.pin_mismatch))
                }
            }
            else -> {
                val child = profile
                if (child != null) {
                    // the parent's own PIN opens any child's profile too (a forgotten PIN never locks a child out)
                    val parentPin = Preferences.isPinSet(this) && Preferences.verifyPin(this, pin)
                    if (parentPin || Profiles.verifyPin(this, child.id, pin)) {
                        // only the parent's PIN clears the wrong-PIN count: a child's own PIN must not reset guesses at the parent's
                        if (parentPin) Preferences.resetFailedPins(this)
                        Profiles.signIn(this, child.id)
                        setResult(RESULT_OK)
                        finish()
                        return
                    }
                } else if (Preferences.verifyPin(this, pin)) {
                    Preferences.resetFailedPins(this)
                    if (next == NEXT_RESULT) {
                        setResult(RESULT_OK)
                        finish()
                        return
                    }
                    ParentSession.unlock()
                    done()
                    return
                }
                // the parent's pad, in kid mode: the wrong-PIN penalty (if the parent turned it on) - a warning first, then time off tomorrow
                val open = System.currentTimeMillis().let { t -> !TimeLimit.state(Preferences.timeSettings(this, t), t).locked }
                val strike = if (child == null && Preferences.isKidMode(this) && !ParentSession.isUnlocked()) Penalty.strike(this, open = open) else null
                PinAlert.wrongPin(this, pin, strike, if (child == null) "the parent PIN pad" else "${child.name.ifEmpty { "a child" }}'s PIN pad")
                placeKeys()
                when {
                    strike?.final == true -> finalPenalty(strike)
                    strike?.warn == true -> warnPenalty()
                    strike != null && strike.minutes > 0 ->
                        showError(getString(if (strike.today) R.string.penalty_taken_today else R.string.penalty_taken, TimeLimit.durationText(strike.minutes * 60_000L)))
                    else -> showError(blockedText() ?: getString(R.string.pin_error_wrong))
                }
            }
        }
        updatePinDisplay()
    }

    /** The digits on the keys: shuffled (when the parent turned that on) each time the pad opens and after every wrong PIN. */
    private fun placeKeys() {
        keys = if (mode == MODE_ENTER && Preferences.isShufflePin(this)) (0..9).shuffled() else (0..9).toList()
        digits.forEachIndexed { i, b -> b.text = keys[i].toString() }
    }

    /** Why the pad takes no PIN right now (turned off for the rest of the lock, or a lockout running), or null. */
    private fun blockedText(): String? {
        val now = System.currentTimeMillis()
        val lock = TimeLimit.state(Preferences.timeSettings(this, now), now)
        val s = PinGuard.load(this)
        if (s.limitUntil > now) return getString(R.string.pin_limit_reached)       // the wrong-PIN penalty's attempt limit: off until tomorrow
        if (PinGuard.isBlocked(s, now, lock)) {
            return if (s.blockedUntil == Long.MAX_VALUE) getString(R.string.pin_blocked)
                   else getString(R.string.pin_blocked_until, TimeLimit.clockText(s.blockedUntil))
        }
        val wait = PinGuard.lockoutRemaining(s, PinGuard.Clock.now(this))
        if (wait <= 0) return null
        return if (wait < 60_000L) getString(R.string.pin_locked_out, (wait + 999) / 1000)
               else getString(R.string.pin_locked_out_min, ((wait + 59_999) / 60_000).toInt())
    }

    /** The attempt limit: what it cost, what tomorrow looks like now, and that the pad is off until then - in a box to close. */
    private fun finalPenalty(strike: Penalty.Strike) {
        val text = Penalty.finalMessage(this, Penalty.outlook(this, System.currentTimeMillis(), strike.tomorrowTotal, strike.today))
        showError(getString(R.string.pin_limit_reached))
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.penalty_final_title)
            .setMessage(text)
            .setCancelable(false)
            .setPositiveButton(R.string.penalty_ok) { _, _ -> finish() }
            .show()
    }

    /** The first wrong parent PIN of the day with the penalty on: the parent's warning, in a box that has to be closed. */
    private fun warnPenalty() {
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.penalty_title)
            .setMessage(Penalty.message(this))
            .setCancelable(false)
            .setPositiveButton(R.string.penalty_ok, null)
            .show()
    }

    private fun done() {
        if (next == NEXT_SETTINGS) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        finish()
    }

    private fun showError(text: String) {
        binding.tvPinError.visibility = View.VISIBLE
        binding.tvPinError.text = text
        binding.tvPinError.removeCallbacks(hideError)
        binding.tvPinError.postDelayed(hideError, 2000)
    }

    private val hideError = Runnable { binding.tvPinError.visibility = View.GONE }
}
