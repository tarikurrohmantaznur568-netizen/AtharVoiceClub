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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query

data class VoiceSeat(
    val seatNumber: Int = 1,
    val userId: String = "",
    val userName: String = "খালি সিট",
    val isMuted: Boolean = true,
    val isSpeaking: Boolean = false
)

data class ChatMessage(
    val senderName: String = "",
    val text: String = "",
    val timestamp: Long = 0L
)

class MainActivity : ComponentActivity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (auth.currentUser == null) {
            auth.signInAnonymously().addOnFailureListener {
                Toast.makeText(this, "Firebase Auth চালু করুন", Toast.LENGTH_SHORT).show()
            }
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF12101E)) {
                    AtharVoiceRoomScreen(auth = auth, db = db)
                }
            }
        }
    }
}

@Composable
fun AtharVoiceRoomScreen(auth: FirebaseAuth, db: FirebaseFirestore) {
    val context = LocalContext.current
    val currentUserId = auth.currentUser?.uid ?: "guest_${(1000..9999).random()}"
    val currentUserName = remember { "User_${currentUserId.takeLast(4)}" }
    val roomId = "main_voice_room"

    var seats by remember { mutableStateOf((1..8).map { VoiceSeat(seatNumber = it) }) }
    var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
    var messageInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val seatsRef = db.collection("rooms").document(roomId).collection("seats")
        seatsRef.addSnapshotListener { snapshot, _ ->
            if (snapshot != null && !snapshot.isEmpty) {
                val updatedMap = snapshot.documents.associate { doc ->
                    val num = doc.getLong("seatNumber")?.toInt() ?: 0
                    num to VoiceSeat(
                        seatNumber = num,
                        userId = doc.getString("userId") ?: "",
                        userName = doc.getString("userName") ?: "খালি সিট",
                        isMuted = doc.getBoolean("isMuted") ?: true,
                        isSpeaking = doc.getBoolean("isSpeaking") ?: false
                    )
                }
                seats = (1..8).map { updatedMap[it] ?: VoiceSeat(seatNumber = it) }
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
                            timestamp = it.getLong("timestamp") ?: 0L
                        )
                    }
                }
            }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Athar Voice Club",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFFFD54F)
        )
        Text(
            text = "রুম আইডি: $roomId • আপনার নাম: $currentUserName",
            fontSize = 12.sp,
            color = Color.LightGray
        )

        Spacer(modifier = Modifier.height(16.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.height(230.dp)
        ) {
            items(seats.size) { index ->
                val seat = seats[index]
                val isOccupied = seat.userId.isNotEmpty()
                val isMine = seat.userId == currentUserId

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable {
                        val seatDoc = db.collection("rooms").document(roomId)
                            .collection("seats").document("seat_${seat.seatNumber}")

                        if (!isOccupied) {
                            seatDoc.set(
                                mapOf(
                                    "seatNumber" to seat.seatNumber,
                                    "userId" to currentUserId,
                                    "userName" to currentUserName,
                                    "isMuted" to false,
                                    "isSpeaking" to true
                                )
                            )
                        } else if (isMine) {
                            seatDoc.delete()
                            Toast.makeText(context, "${seat.seatNumber} নং সিট থেকে নেমে গেছেন", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(if (isOccupied) Color(0xFF3E2D6E) else Color(0xFF231F36))
                            .border(
                                width = if (isOccupied && !seat.isMuted) 2.dp else 1.dp,
                                color = if (isOccupied && !seat.isMuted) Color(0xFF00E676) else Color.Gray,
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = if (isOccupied) Icons.Default.Person else Icons.Default.MicOff,
                            contentDescription = null,
                            tint = if (isOccupied) Color.White else Color.Gray
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isOccupied) seat.userName else "${seat.seatNumber} নং সিট",
                        fontSize = 11.sp,
                        color = if (isMine) Color(0xFFFFD54F) else Color.White,
                        maxLines = 1
                    )
                }
            }
        }

        HorizontalDivider(color = Color(0xFF2E294E), modifier = Modifier.padding(vertical = 8.dp))

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(messages) { msg ->
                Row(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(
                        text = "${msg.senderName}: ",
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF82B1FF),
                        fontSize = 13.sp
                    )
                    Text(text = msg.text, color = Color.White, fontSize = 13.sp)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = messageInput,
                onValueChange = { messageInput = it },
                placeholder = { Text("মেসেজ লিখুন...", fontSize = 13.sp) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (messageInput.isNotBlank()) {
                        db.collection("rooms").document(roomId).collection("messages").add(
                            mapOf(
                                "senderName" to currentUserName,
                                "text" to messageInput.trim(),
                                "timestamp" to System.currentTimeMillis()
                            )
                        )
                        messageInput = ""
                    }
                },
                modifier = Modifier.background(Color(0xFF6200EE), CircleShape)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}
