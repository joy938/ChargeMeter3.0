package com.joy.linkbox

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var mainContainer: LinearLayout
    private lateinit var lockOverlay: LinearLayout
    private lateinit var etPinInput: EditText
    private lateinit var btnUseFingerprint: Button

    private lateinit var etSearch: EditText
    private lateinit var filterRow: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var tvCount: TextView
    private lateinit var btnLockStatus: Button


    private var isLightTheme = false
    private fun cPage() = if (isLightTheme) "#F8FAFC" else "#0B1320"
    private fun cCard() = if (isLightTheme) "#FFFFFF" else "#131E30"
    private fun cSub() = if (isLightTheme) "#F1F5F9" else "#0F172A"
    private fun cStroke() = if (isLightTheme) "#CBD5E1" else "#24324A"
    private fun cText() = if (isLightTheme) "#0F172A" else "#F8FAFC"
    private fun cSubText() = if (isLightTheme) "#475569" else "#94A3B8"
    private fun cBody() = if (isLightTheme) "#334155" else "#CBD5E1"
    private fun cAccent() = if (isLightTheme) "#0284C7" else "#38BDF8"
    private fun cUrl() = if (isLightTheme) "#2563EB" else "#60A5FA"
    private fun cChipBg() = if (isLightTheme) "#E2E8F0" else "#1E293B"
    private fun cChipTxt() = if (isLightTheme) "#1E293B" else "#E2E8F0"
    private fun cPinTxt() = if (isLightTheme) "#B45309" else "#FBBF24"
    private fun cGreenTxt() = if (isLightTheme) "#059669" else "#34D399"
    private fun cRedSoft() = if (isLightTheme) "#FEE2E2" else "#450A0A"
    private fun cRedTxt() = if (isLightTheme) "#DC2626" else "#FCA5A5"

    private fun toggleTheme() {
        getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).edit().putBoolean("is_light", !isLightTheme).apply()
        recreate()
    }

    private var activeFilter = "সব"
    private var searchQuery = ""
    private var isUnlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        isLightTheme = getSharedPreferences("theme_prefs", Context.MODE_PRIVATE).getBoolean("is_light", false)
        setTheme(if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar)
        super.onCreate(savedInstanceState)
        buildUi()
        isUnlocked = !LinkStore.isLockEnabled(this)
        updateLockVisibility()
        if (!isUnlocked && LinkStore.isBiometricEnabled(this)) {
            promptFingerprint()
        }
        renderList()
    }

    override fun onResume() {
        super.onResume()
        updateLockStatusButton()
        renderList()
    }

    override fun onStop() {
        super.onStop()
        if (LinkStore.isLockEnabled(this)) {
            isUnlocked = false
            updateLockVisibility()
        }
    }

    private fun updateLockVisibility() {
        if (LinkStore.isLockEnabled(this) && !isUnlocked) {
            mainContainer.visibility = View.GONE
            lockOverlay.visibility = View.VISIBLE
            etPinInput.setText("")
            btnUseFingerprint.visibility = if (LinkStore.isBiometricEnabled(this) && canUseBiometric()) View.VISIBLE else View.GONE
        } else {
            lockOverlay.visibility = View.GONE
            mainContainer.visibility = View.VISIBLE
        }
    }

    private fun canUseBiometric(): Boolean {
        return try {
            val bm = getSystemService(BiometricManager::class.java)
            bm?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    private fun promptFingerprint() {
        if (!canUseBiometric()) return
        try {
            val cancel = CancellationSignal()
            val prompt = BiometricPrompt.Builder(this)
                .setTitle("LinkBox আনলক")
                .setSubtitle("আপনার ফিঙ্গারপ্রিন্ট দিয়ে প্রবেশ করুন")
                .setNegativeButton("পিন ব্যবহার করুন", mainExecutor) { _, _ -> }
                .build()

            prompt.authenticate(cancel, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    runOnUiThread {
                        isUnlocked = true
                        updateLockVisibility()
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    // User can enter PIN directly
                }
            })
        } catch (_: Exception) {
        }
    }

    private fun updateLockStatusButton() {
        val locked = LinkStore.isLockEnabled(this)
        btnLockStatus.text = if (locked) "🔒 লক চালু" else "🔓 সিকিউরিটি"
        btnLockStatus.background = roundBg(if (locked) "#059669" else cChipBg(), 10, if (locked) "#34D399" else cStroke())
        btnLockStatus.setTextColor(Color.parseColor(if (locked) "#FFFFFF" else cText()))
    }

    private fun renderFilters() {
        filterRow.removeAllViews()
        val filters = listOf("সব", "পিন করা") + LinkStore.DEFAULT_TAGS + listOf("আর্কাইভ")
        for (f in filters) {
            val active = f == activeFilter
            val b = Button(this).apply {
                text = f
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.parseColor(if (active) "#FFFFFF" else cSubText()))
                background = roundBg(if (active) "#0284C7" else cCard(), 10, if (active) "#38BDF8" else cStroke())
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    activeFilter = f
                    renderFilters()
                    renderList()
                }
            }
            filterRow.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        }
    }

    private fun renderList() {
        listContainer.removeAllViews()
        val all = LinkStore.getAll(this)

        val filtered = all.filter { item ->
            val matchFilter = when (activeFilter) {
                "সব" -> !item.archived
                "পিন করা" -> item.pinned && !item.archived
                "আর্কাইভ" -> item.archived
                else -> item.tag == activeFilter && !item.archived
            }
            val q = searchQuery.trim().lowercase()
            val matchQuery = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.url.lowercase().contains(q) ||
                item.note.lowercase().contains(q) ||
                item.tag.lowercase().contains(q)
            matchFilter && matchQuery
        }.sortedWith(compareByDescending<LinkItem> { it.pinned })

        tvCount.text = "মোট ${filtered.size}টি লিংক (${activeFilter})"

        if (filtered.isEmpty()) {
            val emptyBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundBg(cCard(), 16, cStroke())
                setPadding(dp(20), dp(28), dp(20), dp(28))
            }
            emptyBox.addView(makeText("এই তালিকায় কোনো লিংক নেই", 14.5f, cSubText(), bold = true))
            emptyBox.addView(makeText("'+ নতুন লিংক' চাপুন অথবা যেকোনো ব্রাউজার/ইউটিউব থেকে Share ➔ LinkBox দিয়ে সেভ করুন।", 12f, "#64748B").apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            listContainer.addView(emptyBox)
            return
        }

        for (item in filtered) {
            listContainer.addView(buildLinkCard(item), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun buildLinkCard(item: LinkItem): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(cCard(), 16, if (item.pinned) cAccent() else cStroke())
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }

        // Top row: Tag + Date + Pin indicator
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tagBadge = makeText(
            (if (item.pinned) "📌 " else "") + item.tag,
            11f,
            cAccent(),
            bold = true
        ).apply {
            background = roundBg(cSub(), 8, cStroke())
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
        topRow.addView(tagBadge)
        topRow.addView(makeText("  ${item.createdAt}", 11f, "#64748B"), LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(topRow)

        card.addView(makeText(item.title, 15.5f, cText(), bold = true).apply {
            setPadding(0, dp(8), 0, dp(2))
        })
        card.addView(makeText(item.url, 11.5f, cUrl()).apply {
            maxLines = 2
        })
        if (item.note.isNotEmpty()) {
            card.addView(makeText("📝 ${item.note}", 12f, cBody()).apply {
                setPadding(0, dp(6), 0, 0)
            })
        }

        // Action row
        val actScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val actRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }

        actRow.addView(cardBtn("খুলুন", "#0284C7", "#FFFFFF") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
            } catch (_: Exception) {
                Toast.makeText(this, "লিংক খোলা যায়নি", Toast.LENGTH_SHORT).show()
            }
        })
        actRow.addView(cardBtn("কপি", cChipBg(), cChipTxt()) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("LinkBox URL", item.url))
            Toast.makeText(this, "লিংক কপি হয়েছে", Toast.LENGTH_SHORT).show()
        })
        actRow.addView(cardBtn(if (item.pinned) "আনপিন" else "পিন", cChipBg(), cPinTxt()) {
            LinkStore.updateLink(this, item.copy(pinned = !item.pinned))
            renderList()
        })
        actRow.addView(cardBtn(if (item.archived) "ফিরিয়ে আনুন" else "পড়া শেষ", cChipBg(), cGreenTxt()) {
            LinkStore.updateLink(this, item.copy(archived = !item.archived))
            renderList()
        })
        actRow.addView(cardBtn("এডিট", cChipBg(), cSubText()) {
            showAddOrEditDialog(item)
        })
        actRow.addView(cardBtn("মুছুন", cRedSoft(), cRedTxt()) {
            AlertDialog.Builder(this)
                .setTitle("লিংক মুছবেন?")
                .setMessage("\"${item.title}\" তালিকা থেকে স্থায়ীভাবে মুছে যাবে।")
                .setPositiveButton("মুছুন") { _, _ ->
                    LinkStore.deleteLink(this, item.id)
                    renderList()
                }
                .setNegativeButton("না", null)
                .show()
        })

        actScroll.addView(actRow)
        card.addView(actScroll)
        return card
    }

    private fun showAddOrEditDialog(existing: LinkItem?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        val etTitle = EditText(this).apply {
            hint = "টাইটেল (ফাঁকা রাখলে অটো নেবে)"
            setText(existing?.title ?: "")
        }
        val etUrl = EditText(this).apply {
            hint = "https://..."
            setText(existing?.url ?: "")
        }
        val etNote = EditText(this).apply {
            hint = "ছোট নোট (ঐচ্ছিক)"
            setText(existing?.note ?: "")
        }

        var chosenTag = existing?.tag ?: LinkStore.DEFAULT_TAGS[0]
        val tagRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tButtons = ArrayList<Button>()
        fun refreshTagBtns() {
            tButtons.forEach { b ->
                val act = b.text.toString() == chosenTag
                b.setTextColor(Color.parseColor(if (act) "#FFFFFF" else "#64748B"))
                b.setBackgroundColor(Color.parseColor(if (act) "#0284C7" else "#1E293B"))
            }
        }
        for (t in LinkStore.DEFAULT_TAGS) {
            val b = Button(this).apply {
                text = t
                textSize = 11f
                isAllCaps = false
                minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener {
                    chosenTag = t
                    refreshTagBtns()
                }
            }
            tButtons.add(b)
            tagRow.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(5) })
        }
        refreshTagBtns()

        val tagScroll = HorizontalScrollView(this).apply { addView(tagRow) }
        box.addView(etUrl)
        box.addView(etTitle)
        box.addView(etNote)
        box.addView(tagScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "নতুন লিংক সেভ করুন" else "লিংক এডিট করুন")
            .setView(box)
            .setPositiveButton("সেভ") { _, _ ->
                val url = etUrl.text.toString().trim()
                if (url.isEmpty()) {
                    Toast.makeText(this, "লিংক (URL) লিখুন", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (existing == null) {
                    LinkStore.addLink(this, etTitle.text.toString(), url, chosenTag, etNote.text.toString())
                } else {
                    val cleaned = LinkStore.cleanUrl(url)
                    val t = etTitle.text.toString().trim().ifEmpty { LinkStore.guessTitle(cleaned) }
                    LinkStore.updateLink(
                        this,
                        existing.copy(title = t, url = cleaned, tag = chosenTag, note = etNote.text.toString().trim())
                    )
                }
                renderList()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showSecurityDialog() {
        val lockOn = LinkStore.isLockEnabled(this)
        val bioOn = LinkStore.isBiometricEnabled(this)
        val bioStatus = if (canUseBiometric()) (if (bioOn) "চালু" else "বন্ধ") else "ফোনে ফিঙ্গারপ্রিন্ট সেট নেই"

        val options = arrayOf(
            if (lockOn) "🔓 অ্যাপ লক বন্ধ করুন" else "🔒 পিন ও অ্যাপ লক চালু করুন",
            "🔑 পিন কোড সেট / পরিবর্তন করুন",
            "👆 ফিঙ্গারপ্রিন্ট আনলক: $bioStatus",
            "📤 সব লিংক ব্যাকআপ (ক্লিপবোর্ডে কপি)",
            "📥 ব্যাকআপ থেকে রিস্টোর (পেস্ট)",
            "🗑 আর্কাইভ করা সব লিংক মুছুন"
        )

        AlertDialog.Builder(this)
            .setTitle("সিকিউরিটি ও ডেটা ম্যানেজমেন্ট")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (lockOn) {
                            LinkStore.setLockEnabled(this, false)
                            updateLockStatusButton()
                            Toast.makeText(this, "অ্যাপ লক বন্ধ করা হয়েছে", Toast.LENGTH_SHORT).show()
                        } else {
                            if (LinkStore.hasPin(this)) {
                                LinkStore.setLockEnabled(this, true)
                                updateLockStatusButton()
                                Toast.makeText(this, "অ্যাপ লক চালু হয়েছে", Toast.LENGTH_SHORT).show()
                            } else {
                                showSetPinDialog(enableAfter = true)
                            }
                        }
                    }
                    1 -> showSetPinDialog(enableAfter = false)
                    2 -> {
                        val next = !LinkStore.isBiometricEnabled(this)
                        LinkStore.setBiometricEnabled(this, next)
                        Toast.makeText(
                            this,
                            if (next) "ফিঙ্গারপ্রিন্ট আনলক চালু হয়েছে" else "ফিঙ্গারপ্রিন্ট আনলক বন্ধ করা হয়েছে",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    3 -> {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("LinkBox Backup", LinkStore.exportJson(this)))
                        Toast.makeText(this, "সব লিংক ক্লিপবোর্ডে কপি হয়েছে", Toast.LENGTH_SHORT).show()
                    }
                    4 -> showImportDialog()
                    5 -> {
                        val count = LinkStore.deleteArchived(this)
                        renderList()
                        Toast.makeText(this, "${count}টি আর্কাইভ করা লিংক মুছে ফেলা হয়েছে", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun showSetPinDialog(enableAfter: Boolean) {
        val et = EditText(this).apply {
            hint = "৪ থেকে ৮ সংখ্যার পিন দিন"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("নতুন পিন সেট করুন")
            .setView(et)
            .setPositiveButton("সেভ") { _, _ ->
                val pin = et.text.toString().trim()
                if (pin.length < 4) {
                    Toast.makeText(this, "কমপক্ষে ৪ সংখ্যার পিন দিন", Toast.LENGTH_SHORT).show()
                } else {
                    LinkStore.setPin(this, pin)
                    if (enableAfter) LinkStore.setLockEnabled(this, true)
                    updateLockStatusButton()
                    Toast.makeText(this, "পিন সেভ হয়েছে", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showImportDialog() {
        val et = EditText(this).apply {
            hint = "এখানে ব্যাকআপ JSON পেস্ট করুন"
        }
        AlertDialog.Builder(this)
            .setTitle("ব্যাকআপ রিস্টোর")
            .setView(et)
            .setPositiveButton("রিস্টোর") { _, _ ->
                try {
                    val added = LinkStore.importJson(this, et.text.toString())
                    renderList()
                    Toast.makeText(this, "${added}টি নতুন লিংক যোগ হয়েছে", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "সঠিক ব্যাকআপ JSON নয়", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun buildUi() {
        val frame = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(cPage()))
        }

        // Main App Container
        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(26), dp(16), dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(makeText("🔗 LinkBox", 22f, cText(), bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val btnTheme = Button(this).apply {
            text = if (isLightTheme) "🌙" else "☀️"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.parseColor(cText()))
            background = roundBg(cCard(), 10, cStroke())
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setOnClickListener { toggleTheme() }
        }
        header.addView(btnTheme, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        btnLockStatus = Button(this).apply {
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener { showSecurityDialog() }
        }
        val btnAdd = Button(this).apply {
            text = "+ নতুন"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#0284C7", 10)
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { showAddOrEditDialog(null) }
        }
        header.addView(btnLockStatus, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        header.addView(btnAdd)
        mainContainer.addView(header)
        updateLockStatusButton()

        // Search
        etSearch = EditText(this).apply {
            hint = "🔍 টাইটেল, লিংক বা নোট খুঁজুন..."
            textSize = 13.5f
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#64748B"))
            background = roundBg(cCard(), 12, cStroke())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString() ?: ""
                    renderList()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        mainContainer.addView(etSearch, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(10) })

        // Filter chips
        val filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filterScroll.addView(filterRow)
        mainContainer.addView(filterScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        renderFilters()

        tvCount = makeText("মোট ০টি লিংক", 12f, cSubText()).apply {
            setPadding(0, 0, 0, dp(8))
        }
        mainContainer.addView(tvCount)

        val scroll = ScrollView(this)
        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listContainer)
        mainContainer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Lock Overlay Screen
        lockOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor(cPage()))
            setPadding(dp(28), dp(28), dp(28), dp(28))
            visibility = View.GONE
        }
        lockOverlay.addView(makeText("🔒 LinkBox লক করা আছে", 20f, cText(), bold = true))
        lockOverlay.addView(makeText("প্রবেশ করতে পিন দিন অথবা ফিঙ্গারপ্রিন্ট ব্যবহার করুন", 12.5f, cSubText()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(18))
        })

        etPinInput = EditText(this).apply {
            hint = "পিন লিখুন"
            gravity = Gravity.CENTER
            textSize = 18f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setTextColor(Color.parseColor(cText()))
            setHintTextColor(Color.parseColor("#64748B"))
            background = roundBg(cCard(), 14, cStroke())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        lockOverlay.addView(etPinInput, LinearLayout.LayoutParams(dp(220), -2).apply { bottomMargin = dp(12) })

        val btnUnlock = Button(this).apply {
            text = "আনলক করুন"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundBg("#0284C7", 12)
            setOnClickListener {
                val p = etPinInput.text.toString().trim()
                if (LinkStore.verifyPin(this@MainActivity, p)) {
                    isUnlocked = true
                    updateLockVisibility()
                } else {
                    Toast.makeText(this@MainActivity, "ভুল পিন!", Toast.LENGTH_SHORT).show()
                }
            }
        }
        lockOverlay.addView(btnUnlock, LinearLayout.LayoutParams(dp(220), -2).apply { bottomMargin = dp(10) })

        btnUseFingerprint = Button(this).apply {
            text = "👆 ফিঙ্গারপ্রিন্ট দিয়ে খুলুন"
            isAllCaps = false
            setTextColor(Color.parseColor(cAccent()))
            background = roundBg(cCard(), 12, cAccent())
            setOnClickListener { promptFingerprint() }
        }
        lockOverlay.addView(btnUseFingerprint, LinearLayout.LayoutParams(dp(220), -2))

        frame.addView(mainContainer, FrameLayout.LayoutParams(-1, -1))
        frame.addView(lockOverlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
    }

    private fun cardBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11.5f
        isAllCaps = false
        setTextColor(Color.parseColor(textHex))
        background = roundBg(bgHex, 8)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(10), dp(6), dp(10), dp(6))
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) }
        setOnClickListener { onClick() }
    }

    private fun makeText(txt: String, size: Float, colorHex: String, bold: Boolean = false): TextView = TextView(this).apply {
        text = txt
        textSize = size
        setTextColor(Color.parseColor(colorHex))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun roundBg(colorHex: String, radiusDp: Int, strokeHex: String? = null): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(colorHex))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeHex != null) setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
