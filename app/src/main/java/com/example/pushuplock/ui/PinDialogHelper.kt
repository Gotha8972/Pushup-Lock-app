package com.example.pushuplock.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.example.pushuplock.R
import com.example.pushuplock.data.SharedPreferencesManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

object PinDialogHelper {

    private val PIN_REGEX = Regex("^\\d{4}$")
    private const val MIN_SECURITY_ANSWER_LENGTH = 2
    private const val CUSTOM_QUESTION_OPTION = "Custom question..."

    private val PRESET_SECURITY_QUESTIONS = arrayOf(
        "What was the name of your first pet?",
        "What city were you born in?",
        "What is your favorite teacher's name?",
        "What was the name of your elementary school?",
        "What is your favorite movie?",
        CUSTOM_QUESTION_OPTION
    )

    fun showVerifyPinDialog(
        activity: Activity,
        prefsManager: SharedPreferencesManager,
        title: String = "Enter PIN",
        subtitle: String = "Enter your 4-digit PIN to continue.",
        confirmLabel: String = "Unlock",
        allowForgotPin: Boolean = true,
        onSuccess: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_pin, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_pin_title)
        val tvSubtitle = view.findViewById<TextView>(R.id.tv_pin_subtitle)
        val tilPin = view.findViewById<TextInputLayout>(R.id.til_pin)
        val etPin = view.findViewById<TextInputEditText>(R.id.et_pin)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btn_pin_confirm)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btn_pin_cancel)
        val btnForgot = view.findViewById<MaterialButton>(R.id.btn_pin_forgot)

        tvTitle.text = title
        tvSubtitle.text = subtitle
        btnConfirm.text = confirmLabel

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(true)
            .create()

        applyRoundedSurface(activity, dialog)

        if (allowForgotPin && prefsManager.hasSecurityQuestion()) {
            btnForgot.visibility = View.VISIBLE
            btnForgot.setOnClickListener {
                dialog.dismiss()
                showVerifySecurityQuestionDialog(
                    activity = activity,
                    prefsManager = prefsManager
                ) {
                    showCreatePinDialog(
                        activity = activity,
                        prefsManager = prefsManager,
                        title = "Reset PIN",
                        subtitle = "Choose a new 4-digit PIN for your app lists.",
                        confirmLabel = "Save New PIN",
                        includeSecurityQuestion = false
                    ) {
                        Toast.makeText(activity, "PIN reset successfully", Toast.LENGTH_SHORT).show()
                        onSuccess()
                    }
                }
            }
        } else {
            btnForgot.visibility = View.GONE
        }

        etPin.doAfterTextChanged {
            tilPin.error = null
        }

        val submit = {
            val entered = etPin.text?.toString().orEmpty()
            when {
                !PIN_REGEX.matches(entered) -> {
                    tilPin.error = "Enter a 4-digit PIN"
                }
                prefsManager.verifyAppSelectionPin(entered) -> {
                    dialog.dismiss()
                    onSuccess()
                }
                else -> {
                    tilPin.error = "Incorrect PIN. Try again."
                    etPin.text?.clear()
                    etPin.requestFocus()
                }
            }
        }

        btnConfirm.setOnClickListener { submit() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        etPin.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        etPin.requestFocus()
    }

    fun showCreatePinDialog(
        activity: Activity,
        prefsManager: SharedPreferencesManager,
        title: String = "Create App List PIN",
        subtitle: String = "Set a 4-digit PIN to protect your blocked and allowed apps.",
        confirmLabel: String = "Save PIN",
        includeSecurityQuestion: Boolean = false,
        onPinSet: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_pin, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_pin_title)
        val tvSubtitle = view.findViewById<TextView>(R.id.tv_pin_subtitle)
        val tilPin = view.findViewById<TextInputLayout>(R.id.til_pin)
        val etPin = view.findViewById<TextInputEditText>(R.id.et_pin)
        val tilPinConfirm = view.findViewById<TextInputLayout>(R.id.til_pin_confirm)
        val etPinConfirm = view.findViewById<TextInputEditText>(R.id.et_pin_confirm)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btn_pin_confirm)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btn_pin_cancel)

        tvTitle.text = title
        tvSubtitle.text = subtitle
        tilPin.hint = "New 4-digit PIN"
        tilPinConfirm.visibility = View.VISIBLE
        etPin.imeOptions = EditorInfo.IME_ACTION_NEXT
        btnConfirm.text = confirmLabel

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(true)
            .create()

        applyRoundedSurface(activity, dialog)

        etPin.doAfterTextChanged { tilPin.error = null }
        etPinConfirm.doAfterTextChanged { tilPinConfirm.error = null }

        val submit = {
            val pin = etPin.text?.toString().orEmpty()
            val confirm = etPinConfirm.text?.toString().orEmpty()
            when {
                !PIN_REGEX.matches(pin) -> {
                    tilPin.error = "PIN must be 4 digits"
                    etPin.requestFocus()
                }
                confirm != pin -> {
                    tilPinConfirm.error = "PINs do not match"
                    etPinConfirm.requestFocus()
                }
                else -> {
                    prefsManager.setAppSelectionPin(pin)
                    dialog.dismiss()
                    if (includeSecurityQuestion) {
                        showSetSecurityQuestionDialog(
                            activity = activity,
                            prefsManager = prefsManager,
                            title = "Add Recovery Question",
                            subtitle = "Use this question to reset your PIN if you forget it.",
                            confirmLabel = "Save Question",
                            cancelLabel = "Skip for now",
                            onDone = onPinSet
                        )
                    } else {
                        onPinSet()
                    }
                }
            }
        }

        btnConfirm.setOnClickListener { submit() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        etPinConfirm.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        etPin.requestFocus()
    }

    fun showSetSecurityQuestionDialog(
        activity: Activity,
        prefsManager: SharedPreferencesManager,
        title: String = "Recovery Question",
        subtitle: String = "Choose a question to recover your PIN if you forget it.",
        confirmLabel: String = "Save Question",
        cancelLabel: String = "Cancel",
        onDone: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_security_question, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_sq_title)
        val tvSubtitle = view.findViewById<TextView>(R.id.tv_sq_subtitle)
        val tilQuestionPicker = view.findViewById<TextInputLayout>(R.id.til_question_picker)
        val actvQuestion = view.findViewById<AutoCompleteTextView>(R.id.actv_question)
        val tilCustomQuestion = view.findViewById<TextInputLayout>(R.id.til_custom_question)
        val etCustomQuestion = view.findViewById<TextInputEditText>(R.id.et_custom_question)
        val tilAnswer = view.findViewById<TextInputLayout>(R.id.til_security_answer)
        val etAnswer = view.findViewById<TextInputEditText>(R.id.et_security_answer)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btn_sq_confirm)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btn_sq_cancel)

        tvTitle.text = title
        tvSubtitle.text = subtitle
        tilQuestionPicker.visibility = View.VISIBLE
        btnConfirm.text = confirmLabel
        btnCancel.text = cancelLabel

        val adapter = ArrayAdapter(
            activity,
            android.R.layout.simple_dropdown_item_1line,
            PRESET_SECURITY_QUESTIONS
        )
        actvQuestion.setAdapter(adapter)

        val existingQuestion = prefsManager.getSecurityQuestion()
        if (!existingQuestion.isNullOrBlank()) {
            if (PRESET_SECURITY_QUESTIONS.contains(existingQuestion) &&
                existingQuestion != CUSTOM_QUESTION_OPTION
            ) {
                actvQuestion.setText(existingQuestion, false)
            } else {
                actvQuestion.setText(CUSTOM_QUESTION_OPTION, false)
                tilCustomQuestion.visibility = View.VISIBLE
                etCustomQuestion.setText(existingQuestion)
            }
        } else {
            actvQuestion.setText(PRESET_SECURITY_QUESTIONS.first(), false)
        }

        actvQuestion.setOnItemClickListener { _, _, position, _ ->
            tilQuestionPicker.error = null
            val picked = PRESET_SECURITY_QUESTIONS[position]
            if (picked == CUSTOM_QUESTION_OPTION) {
                tilCustomQuestion.visibility = View.VISIBLE
                etCustomQuestion.requestFocus()
            } else {
                tilCustomQuestion.visibility = View.GONE
                tilCustomQuestion.error = null
                etAnswer.requestFocus()
            }
        }

        etCustomQuestion.doAfterTextChanged { tilCustomQuestion.error = null }
        etAnswer.doAfterTextChanged { tilAnswer.error = null }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(true)
            .create()

        applyRoundedSurface(activity, dialog)

        val submit = {
            val selected = actvQuestion.text?.toString()?.trim().orEmpty()
            val finalQuestion = if (selected == CUSTOM_QUESTION_OPTION) {
                etCustomQuestion.text?.toString()?.trim().orEmpty()
            } else {
                selected
            }
            val answer = etAnswer.text?.toString()?.trim().orEmpty()

            when {
                selected.isEmpty() -> {
                    tilQuestionPicker.error = "Select a security question"
                }
                selected == CUSTOM_QUESTION_OPTION && finalQuestion.isEmpty() -> {
                    tilCustomQuestion.error = "Enter your security question"
                    etCustomQuestion.requestFocus()
                }
                answer.length < MIN_SECURITY_ANSWER_LENGTH -> {
                    tilAnswer.error = "Enter at least $MIN_SECURITY_ANSWER_LENGTH characters"
                    etAnswer.requestFocus()
                }
                else -> {
                    prefsManager.setSecurityQuestion(finalQuestion, answer)
                    Toast.makeText(activity, "Recovery question saved", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    onDone()
                }
            }
        }

        btnConfirm.setOnClickListener { submit() }
        btnCancel.setOnClickListener {
            dialog.dismiss()
            onDone()
        }
        etAnswer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.setOnCancelListener { onDone() }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        etAnswer.requestFocus()
    }

    fun showVerifySecurityQuestionDialog(
        activity: Activity,
        prefsManager: SharedPreferencesManager,
        onSuccess: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val question = prefsManager.getSecurityQuestion()
        if (question.isNullOrBlank()) {
            Toast.makeText(activity, "No recovery question is set", Toast.LENGTH_SHORT).show()
            return
        }

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_security_question, null)
        val tvTitle = view.findViewById<TextView>(R.id.tv_sq_title)
        val tvSubtitle = view.findViewById<TextView>(R.id.tv_sq_subtitle)
        val tvSavedQuestion = view.findViewById<TextView>(R.id.tv_saved_question)
        val tilQuestionPicker = view.findViewById<TextInputLayout>(R.id.til_question_picker)
        val tilCustomQuestion = view.findViewById<TextInputLayout>(R.id.til_custom_question)
        val tilAnswer = view.findViewById<TextInputLayout>(R.id.til_security_answer)
        val etAnswer = view.findViewById<TextInputEditText>(R.id.et_security_answer)
        val btnConfirm = view.findViewById<MaterialButton>(R.id.btn_sq_confirm)
        val btnCancel = view.findViewById<MaterialButton>(R.id.btn_sq_cancel)

        tvTitle.text = "Forgot PIN?"
        tvSubtitle.text = "Answer your recovery question to set a new PIN."
        tvSavedQuestion.text = question
        tvSavedQuestion.visibility = View.VISIBLE
        tilQuestionPicker.visibility = View.GONE
        tilCustomQuestion.visibility = View.GONE
        tilAnswer.hint = "Your answer"
        btnConfirm.text = "Verify Answer"
        btnCancel.text = "Cancel"

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(true)
            .create()

        applyRoundedSurface(activity, dialog)

        etAnswer.doAfterTextChanged { tilAnswer.error = null }

        val submit = {
            val entered = etAnswer.text?.toString().orEmpty()
            when {
                entered.trim().isEmpty() -> {
                    tilAnswer.error = "Enter your answer"
                }
                prefsManager.verifySecurityAnswer(entered) -> {
                    dialog.dismiss()
                    onSuccess()
                }
                else -> {
                    tilAnswer.error = "Incorrect answer. Try again."
                    etAnswer.text?.clear()
                    etAnswer.requestFocus()
                }
            }
        }

        btnConfirm.setOnClickListener { submit() }
        btnCancel.setOnClickListener { dialog.dismiss() }
        etAnswer.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }

        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        etAnswer.requestFocus()
    }

    fun showManagePinDialog(
        activity: Activity,
        prefsManager: SharedPreferencesManager,
        onUpdated: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        if (!prefsManager.hasAppSelectionPin()) {
            showCreatePinDialog(
                activity = activity,
                prefsManager = prefsManager,
                includeSecurityQuestion = true,
                onPinSet = {
                    Toast.makeText(activity, "App List PIN enabled", Toast.LENGTH_SHORT).show()
                    onUpdated()
                }
            )
            return
        }

        val recoveryOptionLabel = if (prefsManager.hasSecurityQuestion()) {
            "Update recovery question"
        } else {
            "Set recovery question"
        }

        val options = arrayOf("Change PIN", recoveryOptionLabel, "Remove PIN")
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("App List PIN")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showVerifyPinDialog(
                        activity = activity,
                        prefsManager = prefsManager,
                        title = "Verify Current PIN",
                        subtitle = "Enter your current PIN before setting a new one.",
                        confirmLabel = "Continue"
                    ) {
                        showCreatePinDialog(
                            activity = activity,
                            prefsManager = prefsManager,
                            title = "Set New PIN",
                            subtitle = "Choose a new 4-digit PIN for your app lists.",
                            confirmLabel = "Update PIN",
                            includeSecurityQuestion = false
                        ) {
                            Toast.makeText(activity, "PIN updated", Toast.LENGTH_SHORT).show()
                            onUpdated()
                        }
                    }

                    1 -> showVerifyPinDialog(
                        activity = activity,
                        prefsManager = prefsManager,
                        title = "Verify Current PIN",
                        subtitle = "Enter your current PIN to manage your recovery question.",
                        confirmLabel = "Continue"
                    ) {
                        showSetSecurityQuestionDialog(
                            activity = activity,
                            prefsManager = prefsManager,
                            onDone = onUpdated
                        )
                    }

                    2 -> showVerifyPinDialog(
                        activity = activity,
                        prefsManager = prefsManager,
                        title = "Remove PIN",
                        subtitle = "Enter your current PIN to turn off app list protection.",
                        confirmLabel = "Remove PIN"
                    ) {
                        prefsManager.clearAppSelectionPin()
                        Toast.makeText(activity, "App List PIN removed", Toast.LENGTH_SHORT).show()
                        onUpdated()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .create()

        applyRoundedSurface(activity, dialog)
        dialog.show()
    }

    private fun applyRoundedSurface(activity: Activity, dialog: androidx.appcompat.app.AlertDialog) {
        val radiusPx = 28f * activity.resources.displayMetrics.density
        val surfaceColor = ContextCompat.getColor(activity, R.color.surface_card)
        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(surfaceColor)
        }
        dialog.window?.setBackgroundDrawable(background)
    }
}
