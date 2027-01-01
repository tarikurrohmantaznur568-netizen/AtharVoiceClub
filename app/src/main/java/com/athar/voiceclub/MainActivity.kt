package com.athar.voiceclub

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// আপনার Agora App ID এবং App Certificate
const val AGORA_APP_ID = "15d6cfe8b854427883bf711a880413c5"
const val AGORA_APP_CERTIFICATE = "e13947d56bfa41778e8465cdf85f9513"

// অটোমেটিক Agora RTC Token জেনারেটর (AccessToken v006)
object AgoraTokenGenerator {
    fun buildToken(appId: String, appCertificate: String, channelName: String, uid: Int = 0): String {
        val ts = (System.currentTimeMillis() / 1000L).toInt() + 24 * 3600
        val salt = SecureRandom().nextInt()
        val messages = TreeMap<Short, Int>().apply {
            put(1, ts) // JoinChannel
            put(2, ts) // PublishAudioStream
            put(3, ts) // PublishVideoStream
            put(4, ts) // PublishDataStream
        }

        val baosMsg = ByteArrayOutputStream()
        putInt(baosMsg, salt)
        putInt(baosMsg, ts)
        putShort(baosMsg, messages.size.toShort())
        for ((k, v) in messages) {
            putShort(baosMsg, k)
            putInt(baosMsg, v)
        }
        val m = baosMsg.toByteArray()

        val uidStr = if (uid == 0) "" else uid.toString()
        val toSign = ByteArrayOutputStream().apply {
            write(appId.toByteArray(Charsets.UTF_8))
            write(channelName.toByteArray(Charsets.UTF_8))
            write(uidStr.toByteArray(Charsets.UTF_8))
            write(m)
        }.toByteArray()

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(appCertificate.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = mac.doFinal(toSign)

        val crcChannel = CRC32().apply { update(channelName.toByteArray(Charsets.UTF_8)) }.value.toInt()
        val crcUid = CRC32().apply { update(uidStr.toByteArray(Charsets.UTF_8)) }.value.toInt()

        val content = ByteArrayOutputStream()
        putBytes(content, signature)
        putInt(content, crcChannel)
        putInt(content, crcUid)
        putBytes(content, m)

        return "006$appId${Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)}"
    }

    private fun putShort(out: ByteArrayOutputStream, v: Short) {
        out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v).array())
    }

    private fun putInt(out: ByteArrayOutputStream, v: Int) {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
    }

    private fun putBytes(out: ByteArrayOutputStream, b: ByteArray) {
        putShort(out, b.size.toShort())
        out.write(b)
    }
}

data class VoiceRoomInfo(
    val roomId: String = "",
    val roomName: String = "",
    val hostName: String = "",
    val hostAvatar: String = "👑",
    val createdAt: Long = 0L
)

data class VoiceSeat(
    val seatNumber: Int = 1,
    val userId: String = "",
    val userName: String = "",
    val avatar: String = "👑",
    val isMuted: Boolean = false
)

data class ChatMessage(
    val senderName: String = "",
    val senderAvatar: String = "👑",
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
    val context = LocalContext.current
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var displayName by remember { mutableStateOf("VIP_Member") }
    var userAvatar by remember { mutableStateOf("👑") }
    var userBio by remember { mutableStateOf("Athar Voice Club Royal VIP") }
    var selectedLang by remember { mutableStateOf(AppLang.BN) }
    var activeRoom by remember { mutableStateOf<VoiceRoomInfo?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "ভয়েস চ্যাটের জন্য মাইক্রোফোন পারমিশন দিন", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(currentUser?.uid) {
        val uid = currentUser?.uid ?: return@LaunchedEffect
        db.collection("users").document(uid).get().addOnSuccessListener { doc ->
            if (doc.exists()) {
                displayName = doc.getString("name") ?: displayName
                userAvatar = doc.getString("avatar") ?: userAvatar
                userBio = doc.getString("bio") ?: userBio
            }
        }
    }

    if (currentUser == null) {
        PremiumLoginScreen(
            activity = activity,
            auth = auth,
            selectedLang = selectedLang,
            onLangChange = { selectedLang = it },
            onLoginSuccess = { name ->
                displayName = name
                currentUser = auth.currentUser
                auth.currentUser?.uid?.let { uid ->
                    db.collection("users").document(uid).set(
                        mapOf("name" to name, "avatar" to userAvatar, "bio" to userBio, "vip" to true)
                    )
                }
            }
        )
    } else if (activeRoom != null) {
        PremiumVoiceRoomScreen(
            auth = auth,
            db = db,
            room = activeRoom!!,
            userName = displayName,
            userAvatar = userAvatar,
            selectedLang = selectedLang,
            onLangChange = { selectedLang = it },
            onLeaveRoom = { activeRoom = null }
        )
    } else {
        RoomLobbyScreen(
            db = db,
            userName = displayName,
            userAvatar = userAvatar,
            selectedLang = selectedLang,
            onLangChange = { selectedLang = it },
            onOpenProfile = { showProfileDialog = true },
            onJoinRoom = { room -> activeRoom = room },
            onLogout = {
                auth.signOut()
                currentUser = null
            }
        )
    }

    if (showProfileDialog && currentUser != null) {
        var tempName by remember { mutableStateOf(displayName) }
        var tempAvatar by remember { mutableStateOf(userAvatar) }
        var tempBio by remember { mutableStateOf(userBio) }
        val avatars = listOf("👑", "🦁", "🦅", "💎", "🔥", "🎭", "🚀", "🌹")

        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            containerColor = Color(0xFF1A112E),
            title = { Text("প্রোফাইল এডিট (VIP Free)", color = Color(0xFFFFD700), fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("VIP অবতার বেছে নিন:", fontSize = 12.sp, color = Color.LightGray)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(avatars) { icon ->
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(if (tempAvatar == icon) Color(0xFF7B2CBF) else Color(0xFF2A1D45))
                                    .border(1.dp, if (tempAvatar == icon) Color(0xFFFFD700) else Color.Transparent, CircleShape)
                                    .clickable { tempAvatar = icon }
                            ) {
                                Text(icon, fontSize = 20.sp)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = tempName,
                        onValueChange = { tempName = it },
                        label = { Text("আপনার নাম") },
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tempBio,
                        onValueChange = { tempBio = it },
                        label = { Text("স্ট্যাটাস / বায়ো") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (tempName.isNotBlank()) {
                            displayName = tempName.trim()
                            userAvatar = tempAvatar
                            userBio = tempBio.trim()
                            currentUser?.uid?.let { uid ->
                                db.collection("users").document(uid).set(
                                    mapOf("name" to displayName, "avatar" to userAvatar, "bio" to userBio, "vip" to true)
                                )
                            }
                            showProfileDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B2CBF))
                ) {
                    Text("সেভ করুন")
                }
            },
            dismissButton = {
                TextButton(onClick = { showProfileDialog = false }) {
                    Text("বাতিল", color = Color.LightGray)
                }
            }
        )
    }
}

@Composable
fun RoomLobbyScreen(
    db: FirebaseFirestore,
    userName: String,
    userAvatar: String,
    selectedLang: AppLang,
    onLangChange: (AppLang) -> Unit,
    onOpenProfile: () -> Unit,
    onJoinRoom: (VoiceRoomInfo) -> Unit,
    onLogout: () -> Unit
) {
    var rooms by remember { mutableStateOf(listOf<VoiceRoomInfo>()) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val defaultRoomRef = db.collection("voice_rooms").document("royal_vip_club")
        defaultRoomRef.get().addOnSuccessListener { doc ->
            if (!doc.exists()) {
                defaultRoomRef.set(
                    mapOf(
                        "roomId" to "royal_vip_club",
                        "roomName" to "👑 Royal VIP Lounge",
                        "hostName" to "Athar Official",
                        "hostAvatar" to "👑",
                        "createdAt" to System.currentTimeMillis()
                    )
                )
            }
        }

        db.collection("voice_rooms")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    rooms = snapshot.documents.map {
                        VoiceRoomInfo(
                            roomId = it.getString("roomId") ?: it.id,
                            roomName = it.getString("roomName") ?: "Voice Room",
                            hostName = it.getString("hostName") ?: "Host",
                            hostAvatar = it.getString("hostAvatar") ?: "👑",
                            createdAt = it.getLong("createdAt") ?: 0L
                        )
                    }
                }
            }
    }

    Scaffold(
        containerColor = Color(0xFF0B0914),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = Color(0xFF7B2CBF),
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Create Room", fontWeight = FontWeight.Bold)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Brush.verticalGradient(listOf(Color(0xFF1E1035), Color(0xFF0B0914))))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF23153C))
                        .clickable { onOpenProfile() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(userAvatar, fontSize = 24.sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(userName, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "VIP",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.Black,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFFFD700))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text("🪙 ∞ Coins • প্রোফাইল এডিট ✏️", fontSize = 11.sp, color = Color(0xFFD0A2F7))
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
    var loginTab by remember { mutableStateOf(0) }
    var userIdInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("+880") }
    var otpInput by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1F1135), Color(0xFF0B0914))))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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

        Spacer(modifier = Modifier.height(20.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF7B2CBF), Color(0xFF3C096C))))
                .border(2.dp, Color(0xFFFFD700), CircleShape)
        ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFFFFD700), modifier = Modifier.size(40.dp))
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text("ATHAR VOICE CLUB", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
        Text("VIP FREE • UNLIMITED COINS • FREE GIFTS", fontSize = 11.sp, color = Color(0xFFD0A2F7))

        Spacer(modifier = Modifier.height(18.dp))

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
                        .clickable {
                            loginTab = idx
                            errorMessage = null
                        }
                        .padding(vertical = 10.dp)
                ) {
                    Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // কোনো এরর হলে স্ক্রিনে পরিষ্কারভাবে দেখাবে
        errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF4A0E17))
                    .border(1.dp, Color(0xFFFF5252), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Text(err, color = Color(0xFFFF8A80), fontSize = 12.sp)
            }
        }

        when (loginTab) {
            0 -> {
                OutlinedTextField(
                    value = userIdInput,
                    onValueChange = { userIdInput = it; errorMessage = null },
                    label = { Text("ইউজার ID (যেমন: athar123)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = passwordInput,
                    onValueChange = { passwordInput = it; errorMessage = null },
                    label = { Text("পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val raw = userIdInput.trim()
                        if (raw.isEmpty() || passwordInput.length < 6) {
                            errorMessage = "ইউজার ID লিখুন এবং কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন।"
                            return@Button
                        }
                        isLoading = true
                        errorMessage = null

                        // যেকোনো অক্ষর বা ইমেইল দিলে সেটিকে বৈধ ইমেইল ফরম্যাটে রূপান্তর
                        val email = if (raw.contains("@")) {
                            raw.lowercase()
                        } else {
                            val safeId = raw.lowercase().replace(Regex("[^a-z0-9._-]"), "")
                            val finalId = if (safeId.isEmpty()) "user_${raw.hashCode().toUInt()}" else safeId
                            "$finalId@atharvoiceclub.com"
                        }

                        auth.signInWithEmailAndPassword(email, passwordInput)
                            .addOnSuccessListener {
                                isLoading = false
                                onLoginSuccess(raw)
                            }
                            .addOnFailureListener {
                                auth.createUserWithEmailAndPassword(email, passwordInput)
                                    .addOnSuccessListener {
                                        isLoading = false
                                        onLoginSuccess(raw)
                                    }
                                    .addOnFailureListener { createErr ->
                                        isLoading = false
                                        errorMessage = "লগইন ব্যর্থ: ${createErr.localizedMessage}"
                                    }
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
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it; errorMessage = null },
                    label = { Text("মোবাইল নম্বর (+8801XXXXXXXXX)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
                if (verificationId != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = otpInput,
                        onValueChange = { otpInput = it },
                        label = { Text("৬ সংখ্যার OTP কোড দিন") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        if (verificationId == null) {
                            isLoading = true
                            errorMessage = null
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
                                        errorMessage = "OTP সমস্যা: ${e.localizedMessage}"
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
                            }.addOnFailureListener {
                                errorMessage = "ভুল OTP কোড: ${it.localizedMessage}"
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
                Button(
                    onClick = {
                        isLoading = true
                        errorMessage = null
                        auth.signInAnonymously().addOnSuccessListener { res ->
                            isLoading = false
                            val uid = res.user?.uid?.takeLast(4) ?: "VIP"
                            onLoginSuccess("Google_VIP_$uid")
                        }.addOnFailureListener {
                            isLoading = false
                            errorMessage = "Google/VIP লগইন ব্যর্থ: ${it.localizedMessage}"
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

                IconButton(onClick = onLogout) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Logout", tint = Color(0xFFFF6B6B))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

            Spacer(modifier = Modifier.height(16.dp))
            Text("🔥 লাইভ ভয়েস রুম সমূহ (${rooms.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(rooms) { room ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF281647), Color(0xFF170E29))))
                            .border(1.dp, Color(0xFF5A189A), RoundedCornerShape(16.dp))
                            .clickable { onJoinRoom(room) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF3C096C))
                            ) {
                                Text(room.hostAvatar, fontSize = 26.sp)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(room.roomName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text("Host: ${room.hostName}", fontSize = 12.sp, color = Color(0xFFD0A2F7))
                                Text("🎙️ Live Audio • VIP Room", fontSize = 10.sp, color = Color(0xFF00E676))
                            }
                        }
                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFFFFD700))
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var newRoomName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = Color(0xFF1A112E),
            title = { Text("নতুন ভয়েস রুম খুলুন", color = Color(0xFFFFD700), fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newRoomName,
                    onValueChange = { newRoomName = it },
                    label = { Text("রুমের নাম লিখুন (যেমন: আড্ডা ঘর)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newRoomName.isNotBlank()) {
                            val id = "room_${System.currentTimeMillis()}"
                            val info = VoiceRoomInfo(
                                roomId = id,
                                roomName = newRoomName.trim(),
                                hostName = userName,
                                hostAvatar = userAvatar,
                                createdAt = System.currentTimeMillis()
                            )
                            db.collection("voice_rooms").document(id).set(
                                mapOf(
                                    "roomId" to info.roomId,
                                    "roomName" to info.roomName,
                                    "hostName" to info.hostName,
                                    "hostAvatar" to info.hostAvatar,
                                    "createdAt" to info.createdAt
                                )
                            )
                            showCreateDialog = false
                            onJoinRoom(info)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B2CBF))
                ) {
                    Text("রুম চালু করুন")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("বাতিল", color = Color.LightGray)
                }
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
    var loginTab by remember { mutableStateOf(0) }
    var userIdInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("+880") }
    var otpInput by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1F1135), Color(0xFF0B0914))))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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
    room: VoiceRoomInfo,
    userName: String,
    userAvatar: String,
    selectedLang: AppLang,
    onLangChange: (AppLang) -> Unit,
    onLeaveRoom: () -> Unit
) {
    val context = LocalContext.current
    val currentUserId = auth.currentUser?.uid ?: "vip_user"

    var seats by remember { mutableStateOf((1..8).map { VoiceSeat(seatNumber = it) }) }
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var messageInput by remember { mutableStateOf("") }
    var showGiftSheet by remember { mutableStateOf(false) }
    var activeGiftBanner by remember { mutableStateOf<String?>(null) }
    var rtcEngine by remember { mutableStateOf<RtcEngine?>(null) }
    var voiceStatus by remember { mutableStateOf("Connecting Audio...") }

    val mySeat = seats.find { it.userId == currentUserId }

    DisposableEffect(room.roomId) {
        try {
            val config = RtcEngineConfig().apply {
                mContext = context.applicationContext
                mAppId = AGORA_APP_ID
                mEventHandler = object : IRtcEngineEventHandler() {
                    override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
                        voiceStatus = "Live Voice Connected 🎙️"
                    }
                    override fun onError(err: Int) {
                        voiceStatus = "Voice Error ($err)"
                    }
                }
            }
            val engine = RtcEngine.create(config)
            engine.setChannelProfile(Constants.CHANNEL_PROFILE_LIVE_BROADCASTING)
            engine.setClientRole(Constants.CLIENT_ROLE_AUDIENCE)
            engine.enableAudio()
            engine.setEnableSpeakerphone(true)

            val dynamicToken = AgoraTokenGenerator.buildToken(
                appId = AGORA_APP_ID,
                appCertificate = AGORA_APP_CERTIFICATE,
                channelName = room.roomId,
                uid = 0
            )

            val options = ChannelMediaOptions().apply {
                autoSubscribeAudio = true
                publishMicrophoneTrack = false
            }
            engine.joinChannel(dynamicToken, room.roomId, 0, options)
            rtcEngine = engine
        } catch (e: Exception) {
            voiceStatus = "Audio Init Error"
        }

        onDispose {
            rtcEngine?.leaveChannel()
            RtcEngine.destroy()
            rtcEngine = null
        }
    }

    LaunchedEffect(mySeat?.seatNumber, mySeat?.isMuted) {
        val engine = rtcEngine ?: return@LaunchedEffect
        if (mySeat != null) {
            engine.setClientRole(Constants.CLIENT_ROLE_BROADCASTER)
            engine.muteLocalAudioStream(mySeat.isMuted)
        } else {
            engine.setClientRole(Constants.CLIENT_ROLE_AUDIENCE)
            engine.muteLocalAudioStream(true)
        }
    }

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

    LaunchedEffect(room.roomId) {
        db.collection("voice_rooms").document(room.roomId).collection("seats")
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    val map = snapshot.documents.associate { doc ->
                        val num = doc.getLong("seatNumber")?.toInt() ?: 0
                        num to VoiceSeat(
                            seatNumber = num,
                            userId = doc.getString("userId") ?: "",
                            userName = doc.getString("userName") ?: "",
                            avatar = doc.getString("avatar") ?: "👑",
                            isMuted = doc.getBoolean("isMuted") ?: false
                        )
                    }
                    seats = (1..8).map { map[it] ?: VoiceSeat(seatNumber = it) }
                }
            }

        db.collection("voice_rooms").document(room.roomId).collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot != null) {
                    messages = snapshot.documents.map {
                        ChatMessage(
                            senderName = it.getString("senderName") ?: "",
                            senderAvatar = it.getString("senderAvatar") ?: "👑",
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (mySeat != null) {
                        db.collection("voice_rooms").document(room.roomId)
                            .collection("seats").document("seat_${mySeat.seatNumber}").delete()
                    }
                    onLeaveRoom()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column {
                    Text(room.roomName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("$voiceStatus • 🪙 ∞ Coins", fontSize = 11.sp, color = Color(0xFF00E676))
                }
            }

            if (mySeat != null) {
                IconButton(
                    onClick = {
                        db.collection("voice_rooms").document(room.roomId)
                            .collection("seats").document("seat_${mySeat.seatNumber}")
                            .update("isMuted", !mySeat.isMuted)
                    },
                    modifier = Modifier.background(if (mySeat.isMuted) Color(0xFFB00020) else Color(0xFF00C853), CircleShape)
                ) {
                    Icon(
                        imageVector = if (mySeat.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = "Mic Toggle",
                        tint = Color.White
                    )
                }
            }
        }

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
                        val seatRef = db.collection("voice_rooms").document(room.roomId)
                            .collection("seats").document("seat_${seat.seatNumber}")

                        if (!isOccupied) {
                            seatRef.set(
                                mapOf(
                                    "seatNumber" to seat.seatNumber,
                                    "userId" to currentUserId,
                                    "userName" to userName,
                                    "avatar" to userAvatar,
                                    "isMuted" to false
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
                                color = when {
                                    isOccupied && !seat.isMuted -> Color(0xFF00E676)
                                    isOccupied -> Color(0xFFFFD700)
                                    else -> Color(0xFF4A3B69)
                                },
                                shape = CircleShape
                            )
                    ) {
                        if (isOccupied) {
                            Text(seat.avatar, fontSize = 26.sp)
                        } else {
                            Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF9D4EDD))
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isOccupied) (if (seat.isMuted) "🔇 ${seat.userName}" else "🎙️ ${seat.userName}") else "$emptySeatLabel ${seat.seatNumber}",
                        fontSize = 10.sp,
                        color = if (isMine) Color(0xFFFFD700) else Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = Color(0xFF2E1E4A), modifier = Modifier.padding(vertical = 6.dp))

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
                            text = "${msg.senderAvatar} ${msg.senderName}: ",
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
                                    db.collection("voice_rooms").document(room.roomId).collection("messages").add(
                                        mapOf(
                                            "senderName" to userName,
                                            "senderAvatar" to userAvatar,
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
                        db.collection("voice_rooms").document(room.roomId).collection("messages").add(
                            mapOf(
                                "senderName" to userName,
                                "senderAvatar" to userAvatar,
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
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}
