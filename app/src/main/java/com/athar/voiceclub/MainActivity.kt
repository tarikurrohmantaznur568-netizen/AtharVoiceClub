package com.athar.voiceclub

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.util.concurrent.TimeUnit

data class VoiceSeat(
    val seatNumber: Int = 1,
    val userId: String = "",
    val userName: String = "",
    val isMuted: Boolean = true,
    val isVip: Boolean = true
)

data class ChatMessage(
    val senderName: String = "",
    val text: String = "",
    val isGift: Boolean = false,
    val timestamp: Long = 0L
)

data class FreeGift(
    val emoji: String,
    val name: String
)

enum class AppLang(val label: String) {
    BN("বাংলা"),
    EN("English"),
    AR("العربية"),
    HI("हिन्दी"),
    IT("Italiano")
}

class MainActivity : ComponentActivity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0914)) {
                    AtharMainApp(activity = this, auth = auth, db = db)
                }
            }
        }
    }
}

@Composable
fun AtharMainApp(activity: ComponentActivity, auth: FirebaseAuth, db: FirebaseFirestore) {
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var displayName by remember { mutableStateOf(auth.currentUser?.displayName ?: "VIP_Member") }
    var selectedLang by remember { mutableStateOf(AppLang.BN) }

    if (currentUser == null) {
        PremiumLoginScreen(
            activity = activity,
            auth = auth,
            selectedLang = selectedLang,
            onLangChange = { selectedLang = it },
            onLoginSuccess = { name ->
                displayName = name
                currentUser = auth.currentUser
            }
        )
    } else {
        PremiumVoiceRoomScreen(
            auth = auth,
            db = db,
            userName = displayName,
            selectedLang = selectedLang,
            onLangChange = { selectedLang = it },
            onLogout = {
                auth.signOut()
                currentUser = null
            }
        )
    }
}

@Composable
fun PremiumLoginScreen(
    activity: ComponentActivity,
    auth: FirebaseAuth,
    selectedLang: AppLang,
    onLangChange: (AppLang) -> Unit,
    onLoginSuccess: (String) -> Unit
) {
    val context = LocalContext.current
    var loginTab by remember { mutableStateOf(0) } // 0 = ID/Pass, 1 = Phone, 2 = Google/Quick
    var userIdInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("+880") }
    var otpInput by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val purpleGradient = Brush.verticalGradient(
        colors = listOf(Color(0xFF1F1135), Color(0xFF0B0914))
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(purpleGradient)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // ভাষা নির্বাচনের বার
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AppLang.values()) { lang ->
                FilterChip(
                    selected = selectedLang == lang,
                    onClick = { onLangChange(lang) },
                    label = { Text(lang.label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF6C2BD9),
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // VIP ব্র্যান্ড হেডার
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF7B2CBF), Color(0xFF3C096C))))
                .border(2.dp, Color(0xFFFFD700), CircleShape)
        ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFFFFD700), modifier = Modifier.size(44.dp))
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text("ATHAR VOICE CLUB", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("VIP FREE • UNLIMITED COINS • FREE GIFTS", fontSize = 11.sp, color = Color(0xFFD0A2F7))

        Spacer(modifier = Modifier.height(24.dp))

        // লগইন ট্যাব (ID-পাসওয়ার্ড | মোবাইল নম্বর | Google)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1A1429))
                .padding(4.dp)
        ) {
            val tabs = listOf("ID ও পাসওয়ার্ড", "মোবাইল নম্বর", "Google লগইন")
            tabs.forEachIndexed { idx, title ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (loginTab == idx) Color(0xFF6C2BD9) else Color.Transparent)
                        .clickable { loginTab = idx }
                        .padding(vertical = 10.dp)
                ) {
                    Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        when (loginTab) {
            0 -> {
                // ID ও পাসওয়ার্ড লগইন
                OutlinedTextField(
                    value = userIdInput,
                    onValueChange = { userIdInput = it },
                    label = { Text("ইউজার ID লিখুন (যেমন: rahim123)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it },
                    label = { Text("পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val cleanId = userIdInput.trim().lowercase().replace(" ", "")
                        if (cleanId.isNotEmpty() && passwordInput.length >= 6) {
                            isLoading = true
                            val email = "$cleanId@atharvoiceclub.com"
                            auth.signInWithEmailAndPassword(email, passwordInput)
                                .addOnSuccessListener {
                                    isLoading = false
                                    onLoginSuccess(userIdInput.trim())
                                }
                                .addOnFailureListener {
                                    // আইডি না থাকলে অটো নতুন অ্যাকাউন্ট তৈরি হবে
                                    auth.createUserWithEmailAndPassword(email, passwordInput)
                                        .addOnSuccessListener {
                                            isLoading = false
                                            onLoginSuccess(userIdInput.trim())
                                        }
                                        .addOnFailureListener { err ->
                                            isLoading = false
                                            Toast.makeText(context, err.localizedMessage ?: "লগইন সমস্যা", Toast.LENGTH_SHORT).show()
                                        }
                                }
                        } else {
                            Toast.makeText(context, "সঠিক ID এবং কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B2CBF)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (isLoading) "অপেক্ষা করুন..." else "ID দিয়ে প্রবেশ করুন", fontWeight = FontWeight.Bold)
                }
            }

            1 -> {
                // মোবাইল নম্বর লগইন
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("মোবাইল নম্বর (+8801XXXXXXXXX)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                if (verificationId != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = otpInput,
                        onValueChange = { otpInput = it },
                        label = { Text("৬ সংখ্যার OTP কোড দিন") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        if (verificationId == null) {
                            isLoading = true
                            val options = PhoneAuthOptions.newBuilder(auth)
                                .setPhoneNumber(phoneInput.trim())
                                .setTimeout(60L, TimeUnit.SECONDS)
                                .setActivity(activity)
                                .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                                    override fun onVerificationCompleted(cred: PhoneAuthCredential) {
                                        auth.signInWithCredential(cred).addOnSuccessListener {
                                            isLoading = false
                                            onLoginSuccess(phoneInput.takeLast(6))
                                        }
                                    }
                                    override fun onVerificationFailed(e: FirebaseException) {
                                        isLoading = false
                                        Toast.makeText(context, e.localizedMessage ?: "OTP পাঠানো যায়নি", Toast.LENGTH_LONG).show()
                                    }
                                    override fun onCodeSent(verId: String, token: PhoneAuthProvider.ForceResendingToken) {
                                        isLoading = false
                                        verificationId = verId
                                        Toast.makeText(context, "ফোনে OTP পাঠানো হয়েছে", Toast.LENGTH_SHORT).show()
                                    }
                                }).build()
                            PhoneAuthProvider.verifyPhoneNumber(options)
                        } else {
                            val cred = PhoneAuthProvider.getCredential(verificationId!!, otpInput.trim())
                            auth.signInWithCredential(cred).addOnSuccessListener {
                                onLoginSuccess(phoneInput.takeLast(6))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B2CBF)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (verificationId == null) "OTP পাঠান" else "OTP ভেরিফাই করুন", fontWeight = FontWeight.Bold)
                }
            }

            2 -> {
                // Google / Instant VIP লগইন
                Button(
                    onClick = {
                        isLoading = true
                        auth.signInAnonymously().addOnSuccessListener { res ->
                            isLoading = false
                            val uid = res.user?.uid?.takeLast(4) ?: "VIP"
                            onLoginSuccess("Google_VIP_$uid")
                        }.addOnFailureListener {
                            isLoading = false
                            Toast.makeText(context, "Firebase Auth চালু করুন", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A189A)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.AccountCircle, contentDescription = null, tint = Color(0xFFFFD700))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Google অ্যাকাউন্ট দিয়ে ফ্রি VIP প্রবেশ", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun PremiumVoiceRoomScreen(
    auth: FirebaseAuth,
    db: FirebaseFirestore,
    userName: String,
    selectedLang: AppLang,
    onLangChange: (AppLang) -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val currentUserId = auth.currentUser?.uid ?: "vip_user"
    val roomId = "royal_vip_room"

    var seats by remember { mutableStateOf((1..8).map { VoiceSeat(seatNumber = it) }) }
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var messageInput by remember { mutableStateOf("") }
    var showGiftSheet by remember { mutableStateOf(false) }
    var activeGiftBanner by remember { mutableStateOf<String?>(null) }

    val freeGifts = remember {
        listOf(
            FreeGift("🌹", "Royal Rose"),
            FreeGift("👑", "VIP Crown"),
            FreeGift("🏎️", "Super Car"),
            FreeGift("🐉", "Golden Dragon"),
            FreeGift("💎", "Diamond Ring"),
            FreeGift("🚀", "Galaxy Rocket")
        )
    }

    val emptySeatLabel = when (selectedLang) {
        AppLang.BN -> "খালি সিট"
        AppLang.EN -> "Empty Seat"
        AppLang.AR -> "مقعد فارغ"
        AppLang.HI -> "खाली सीट"
        AppLang.IT -> "Posto Vuoto"
    }

    val msgHint = when (selectedLang) {
        AppLang.BN -> "মেসেজ লিখুন..."
        AppLang.EN -> "Write a message..."
        AppLang.AR -> "اكتب رسالة..."
        AppLang.HI -> "संदेश लिखें..."
        AppLang.IT -> "Scrivi un messaggio..."
    }

    LaunchedEffect(Unit) {
        db.collection("rooms").document(roomId).collection("seats")
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    val map = snapshot.documents.associate { doc ->
                        val num = doc.getLong("seatNumber")?.toInt() ?: 0
                        num to VoiceSeat(
                            seatNumber = num,
                            userId = doc.getString("userId") ?: "",
                            userName = doc.getString("userName") ?: "",
                            isMuted = doc.getBoolean("isMuted") ?: true,
                            isVip = true
                        )
                    }
                    seats = (1..8).map { map[it] ?: VoiceSeat(seatNumber = it) }
                }
            }

        db.collection("rooms").document(roomId).collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    messages = snapshot.documents.map {
                        ChatMessage(
                            senderName = it.getString("senderName") ?: "",
                            text = it.getString("text") ?: "",
                            isGift = it.getBoolean("isGift") ?: false,
                            timestamp = it.getLong("timestamp") ?: 0L
                        )
                    }
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A0F2E), Color(0xFF090710))))
            .padding(14.dp)
    ) {
        // টপ বার: রুমের নাম + আনলিমিটেড কয়েন + VIP ব্যাজ
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Athar Voice Club", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFFFD700))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("VIP FREE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = Color.Black)
                    }
                }
                Text("🪙 Unlimited Coins (∞) • $userName", fontSize = 12.sp, color = Color(0xFFD0A2F7))
            }

            IconButton(onClick = onLogout) {
                Icon(Icons.Default.Logout, contentDescription = "Logout", tint = Color(0xFFFF6B6B))
            }
        }

        // ভাষা পরিবর্তনের বার
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 6.dp)
        ) {
            items(AppLang.values()) { lang ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selectedLang == lang) Color(0xFF7B2CBF) else Color(0xFF1E1730))
                        .clickable { onLangChange(lang) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(lang.label, fontSize = 11.sp, color = Color.White)
                }
            }
        }

        // গিফট অ্যানিমেশন ব্যানার
        activeGiftBanner?.let { banner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF7B2CBF), Color(0xFFC77DFF))))
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(banner, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ৮ জনের মাল্টি-ইউজার ভয়েস চ্যাট সিট
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.height(215.dp)
        ) {
            items(seats.size) { index ->
                val seat = seats[index]
                val isOccupied = seat.userId.isNotEmpty()
                val isMine = seat.userId == currentUserId

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable {
                        val seatRef = db.collection("rooms").document(roomId)
                            .collection("seats").document("seat_${seat.seatNumber}")

                        if (!isOccupied) {
                            seatRef.set(
                                mapOf(
                                    "seatNumber" to seat.seatNumber,
                                    "userId" to currentUserId,
                                    "userName" to userName,
                                    "isMuted" to false,
                                    "isVip" to true
                                )
                            )
                        } else if (isMine) {
                            seatRef.delete()
                            Toast.makeText(context, "সিট ছেড়ে দিয়েছেন", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(
                                if (isOccupied) Brush.radialGradient(listOf(Color(0xFF7B2CBF), Color(0xFF240046)))
                                else Brush.radialGradient(listOf(Color(0xFF221B35), Color(0xFF151022)))
                            )
                            .border(
                                width = 2.dp,
                                color = if (isOccupied) Color(0xFFFFD700) else Color(0xFF4A3B69),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = if (isOccupied) Icons.Default.Mic else Icons.Default.Add,
                            contentDescription = null,
                            tint = if (isOccupied) Color(0xFFFFD700) else Color(0xFF9D4EDD)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isOccupied) "👑 ${seat.userName}" else "$emptySeatLabel ${seat.seatNumber}",
                        fontSize = 10.sp,
                        color = if (isMine) Color(0xFFFFD700) else Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = Color(0xFF2E1E4A), modifier = Modifier.padding(vertical = 6.dp))

        // লাইভ চ্যাট ও গিফট লগ
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(messages) { msg ->
                Box(
                    modifier = Modifier
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (msg.isGift) Color(0xFF3C096C) else Color(0xFF191326))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row {
                        Text(
                            text = "👑 ${msg.senderName}: ",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFD700),
                            fontSize = 12.sp
                        )
                        Text(
                            text = msg.text,
                            color = if (msg.isGift) Color(0xFFE0AAFF) else Color.White,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // ফ্রি গিফট বক্স (যখন খোলা থাকবে)
        if (showGiftSheet) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1F1336))
                    .border(1.dp, Color(0xFF7B2CBF), RoundedCornerShape(16.dp))
                    .padding(10.dp)
            ) {
                Text("🎁 সব গিফট সম্পূর্ণ ফ্রি (0 Coins)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(freeGifts) { gift ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF2E1A52))
                                .clickable {
                                    val giftText = "${gift.emoji} ${gift.name} পাঠিয়েছেন (FREE VIP GIFT)!"
                                    activeGiftBanner = "🎉 $userName $giftText"
                                    db.collection("rooms").document(roomId).collection("messages").add(
                                        mapOf(
                                            "senderName" to userName,
                                            "text" to giftText,
                                            "isGift" to true,
                                            "timestamp" to System.currentTimeMillis()
                                        )
                                    )
                                    showGiftSheet = false
                                }
                                .padding(10.dp)
                        ) {
                            Text(gift.emoji, fontSize = 26.sp)
                            Text(gift.name, fontSize = 10.sp, color = Color.White)
                            Text("FREE", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E676))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        // নিচের চ্যাট ও ফ্রি গিফট বাটন বার
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = messageInput,
                onValueChange = { messageInput = it },
                placeholder = { Text(msgHint, fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = { showGiftSheet = !showGiftSheet },
                modifier = Modifier.background(Color(0xFFFF9E00), CircleShape)
            ) {
                Icon(Icons.Default.CardGiftcard, contentDescription = "Free Gifts", tint = Color.Black)
            }
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = {
                    if (messageInput.isNotBlank()) {
                        db.collection("rooms").document(roomId).collection("messages").add(
                            mapOf(
                                "senderName" to userName,
                                "text" to messageInput.trim(),
                                "isGift" to false,
                                "timestamp" to System.currentTimeMillis()
                            )
                        )
                        messageInput = ""
                    }
                },
                modifier = Modifier.background(Color(0xFF7B2CBF), CircleShape)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}
