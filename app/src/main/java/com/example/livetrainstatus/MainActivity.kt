package com.example.livetrainstatus

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.*

// --- Theme Definition ---
object AppTheme {
    private val DarkColorScheme = darkColorScheme(
        primary = Color(0xFF60A5FA), // Blue-400
        onPrimary = Color(0xFF0F172A),
        background = Color(0xFF020617), // Slate-950
        surface = Color(0xFF1E293B), // Slate-800
        onSurface = Color(0xFFF1F5F9), // Slate-100
        surfaceVariant = Color(0xFF334155), // Slate-700
        onSurfaceVariant = Color(0xFFCBD5E1), // Slate-300
        error = Color(0xFFF87171), // Red-400
        errorContainer = Color(0xFF7F1D1D) // Red-900
    )

    private val LightColorScheme = lightColorScheme(
        primary = Color(0xFF2563EB), // Blue-600
        onPrimary = Color.White,
        background = Color(0xFFF8FAFC), // Lighter Slate-50 background
        surface = Color.White,
        onSurface = Color(0xFF1E293B), // Slate-800
        surfaceVariant = Color.White,
        onSurfaceVariant = Color(0xFF334155), // Slate-700
        error = Color(0xFFB91C1C), // Red-700
        errorContainer = Color(0xFFFEE2E2) // Red-100
    )

    // Status Colors
    val Passed = Color(0xFF22C55E) // Green-500
    val Current = Color(0xFF3B82F6) // Blue-500
    val Upcoming = Color(0xFF94A3B8) // Slate-400

    // Progress & Delay Colors
    val Progress = Color(0xFF60A5FA) // Blue-400
    val OnTime = Color(0xFF15803D) // Green-700
    val Delayed = Color(0xFFB45309) // Orange-700


    val Typography = Typography(
        bodyLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.5.sp
        )
    )

    @Composable
    fun LiveTrainStatusTheme(
        darkTheme: Boolean = isSystemInDarkTheme(),
        content: @Composable () -> Unit
    ) {
        val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}


// --- Data Classes for Live Train Status ---
data class TrainStatusData(val trainStatusMessage: String, val currentStation: String, val stations: List<Station>)
data class Station(val stationCode: String, val stationName: String, val arrivalTime: String, val actualArrivalTime: String?, val expectedPlatform: String?, val distance: String)
data class TrainInfo(val trainName: String, val trainNumber: String)
data class ApiResponse(val body: ResponseBody?, val status: Status)
data class ResponseBody(@SerializedName("current_station") val currentStation: String, @SerializedName("train_status_message") val trainStatusMessage: String, val stations: List<ApiStation>)
data class ApiStation(@SerializedName("stationCode") val stationCode: String, @SerializedName("stationName") val stationName: String, @SerializedName("arrivalTime") val arrivalTime: String, @SerializedName("actual_arrival_time") val actualArrivalTime: String?, @SerializedName("expected_platform") val expectedPlatform: String?, @SerializedName("distance") val distance: String)
data class Status(val result: String, val message: Message)
data class Message(val title: String, val message: String)
data class TrainSearchResponse(val body: List<TrainSearchBody>?)
data class TrainSearchBody(val trains: List<TrainDetails>?)
data class TrainDetails(val trainName: String, val trainNumber: String)

// --- Data Classes for PNR Status ---
data class PnrResponse(
    val pnrNo: String,
    val departureDate: String,
    val arrivalDate: String,
    val trainNum: String,
    val trainName: String,
    val stationFrom: String,
    val stationTo: String,
    val reservationUpTo: String,
    val boardingPoint: String,
    val journeyClass: String,
    val noOfPassenger: Int,
    val chartStts: String,
    @SerializedName("passengerDetailsDTO") val passengerDetails: List<PassengerDetailsDTO>,
    val errorMsg: String?
)

data class PassengerDetailsDTO(
    val serialNo: Int,
    val name: String,
    val age: Int,
    val gender: String,
    val coachNo: String,
    val seatNo: String,
    @SerializedName("seatStts") val seatStatus: String,
    @SerializedName("quotaCode") val quota: String,
    val displayName: String
)


// --- Sealed class for UI State Management ---
sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(val trainInfo: TrainInfo, val statusData: TrainStatusData) : UiState()
    data class PnrSuccess(val pnrData: PnrResponse) : UiState()
    data class Error(val message: String) : UiState()
}

// --- App Navigation ---
sealed class Screen {
    object LiveStatus : Screen()
    object PnrStatus : Screen()
    object AboutUs : Screen()
}

// --- Networking Client ---
object ApiClient {
    private val client = OkHttpClient()
    private val gson = Gson()
    private const val API_KEY = "babb0a0832msh1097f92d2006e14p12f8c9jsn6d47afc99864"
    private const val TAG = "ApiClient"

    suspend fun getTrainStatus(trainNumber: String, date: String): Result<ApiResponse> {
        val request = Request.Builder()
            .url("https://indian-railway-irctc.p.rapidapi.com/api/trains/v1/train/status?departure_date=$date&isH5=true&client=web&deviceIdentifier=Mozilla%2520Firefox-138.0.0.0&train_number=$trainNumber")
            .get()
            .addHeader("x-rapidapi-key", API_KEY)
            .addHeader("x-rapidapi-host", "indian-railway-irctc.p.rapidapi.com")
            .addHeader("x-rapid-api", "rapid-api-database") // FIX: Added missing required header
            .build()
        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val responseBody = response.body?.string()
                    val apiResponse = gson.fromJson(responseBody, ApiResponse::class.java)
                    Result.success(apiResponse)
                } else {
                    Result.failure(Exception("API Error: ${response.code} ${response.message}"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun getTrainName(trainNumber: String): Result<String> {
        val request = Request.Builder()
            .url("https://indian-railway-irctc.p.rapidapi.com/api/trains-search/v1/train/$trainNumber?isH5=true&client=web&deviceIdentifier=Mozilla%2520Firefox-138.0.0.0")
            .get()
            .addHeader("x-rapidapi-key", API_KEY)
            .addHeader("x-rapidapi-host", "indian-railway-irctc.p.rapidapi.com")
            .addHeader("x-rapid-api", "rapid-api-database") // FIX: Added missing required header
            .build()
        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val responseBody = response.body?.string()
                    val searchResponse = gson.fromJson(responseBody, TrainSearchResponse::class.java)
                    val trainName = searchResponse.body?.firstOrNull()?.trains?.firstOrNull()?.trainName
                    if (trainName != null) Result.success("$trainName ($trainNumber)")
                    else Result.failure(Exception("Train name not found"))
                } else {
                    Result.failure(Exception("API Error: ${response.code}"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun getPnrStatus(pnrNumber: String): Result<PnrResponse> {
        val request = Request.Builder()
            .url("https://real-time-pnr-status-api-for-indian-railways.p.rapidapi.com/name/$pnrNumber")
            .get()
            .addHeader("x-rapidapi-key", API_KEY)
            .addHeader("x-rapidapi-host", "real-time-pnr-status-api-for-indian-railways.p.rapidapi.com")
            .build()
        return withContext(Dispatchers.IO) {
            try {
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val responseBody = response.body?.string()
                    Log.d(TAG, "getPnrStatus Success Response: $responseBody")
                    val pnrResponse = gson.fromJson(responseBody, PnrResponse::class.java)
                    if (pnrResponse.errorMsg.isNullOrEmpty()) {
                        Result.success(pnrResponse)
                    } else {
                        Result.failure(Exception(pnrResponse.errorMsg))
                    }
                } else {
                    Log.e(TAG, "getPnrStatus Error: ${response.code} ${response.message}")
                    Result.failure(Exception("API Error: ${response.code}"))
                }
            } catch (e: Exception) {
                Log.e(TAG, "getPnrStatus Exception", e)
                Result.failure(e)
            }
        }
    }
}


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme.LiveTrainStatusTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TrainApp()
                }
            }
        }
    }
}

@Composable
fun TrainApp() {
    var currentScreen by remember { mutableStateOf<Screen>(Screen.LiveStatus) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            DrawerContent(
                currentScreen = currentScreen,
                onNavigate = { screen ->
                    currentScreen = screen
                    coroutineScope.launch { drawerState.close() }
                }
            )
        }
    ) {
        when (currentScreen) {
            is Screen.LiveStatus -> LiveTrainStatusScreen(
                onMenuClick = { coroutineScope.launch { drawerState.open() } }
            )
            is Screen.PnrStatus -> PnrStatusScreen(
                onMenuClick = { coroutineScope.launch { drawerState.open() } }
            )
            is Screen.AboutUs -> AboutUsScreen(
                onMenuClick = { coroutineScope.launch { drawerState.open() } }
            )
        }
    }
}


@OptIn(ExperimentalAnimationApi::class)
@Composable
fun LiveTrainStatusScreen(onMenuClick: () -> Unit) {
    var trainNumber by remember { mutableStateOf("18233") }
    var departureDate by remember { mutableStateOf("Yesterday") }
    val dateOptions = listOf("Yesterday", "Today", "Tomorrow")
    var uiState by remember { mutableStateOf<UiState>(UiState.Idle) }
    val coroutineScope = rememberCoroutineScope()

    fun fetchTrainStatus() {
        if (trainNumber.isBlank()) {
            coroutineScope.launch { uiState = UiState.Error("Please enter a valid train number.") }
            return
        }
        coroutineScope.launch {
            uiState = UiState.Loading
            val dateString = getDateString(departureDate)
            val statusResult = ApiClient.getTrainStatus(trainNumber, dateString)
            val nameResult = ApiClient.getTrainName(trainNumber)
            statusResult.onSuccess { apiResponse ->
                if (apiResponse.status.result == "success" && apiResponse.body != null && apiResponse.body.stations.isNotEmpty()) {
                    val body = apiResponse.body
                    val trainName = nameResult.getOrNull() ?: "Train #$trainNumber"
                    val mappedStations = body.stations.map { Station(it.stationCode, it.stationName, it.arrivalTime, it.actualArrivalTime, if (it.expectedPlatform.isNullOrBlank() || it.expectedPlatform == "-") "N/A" else it.expectedPlatform, it.distance) }
                    val statusData = TrainStatusData(body.trainStatusMessage.replace(Regex("<.*?>"), ""), body.currentStation, mappedStations)
                    uiState = UiState.Success(TrainInfo(trainName, trainNumber), statusData)
                } else {
                    uiState = UiState.Error(apiResponse.status.message.message)
                }
            }.onFailure {
                uiState = UiState.Error("Failed to fetch data: ${it.message}")
            }
        }
    }

    Scaffold(
        topBar = { Header(title = "Live Train Status", onMenuClick = onMenuClick) },
        floatingActionButton = {
            if (uiState !is UiState.Loading) {
                FloatingActionButton(onClick = { fetchTrainStatus() }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary) {
                    Icon(Icons.Default.Search, contentDescription = "Check Status", tint = Color.White)
                }
            }
        }
    ) { paddingValues ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Spacer(Modifier.height(16.dp)) }
            item { TrainInputForm(trainNumber, { trainNumber = it }, departureDate, { departureDate = it }, dateOptions) }
            item { Spacer(modifier = Modifier.height(24.dp)) }
            item {
                AnimatedContent(targetState = uiState, transitionSpec = { fadeIn(tween(300)) + slideInVertically(tween(300), initialOffsetY = { it / 4 }) with fadeOut(tween(300)) }, label = "") { state ->
                    ResultSection(state)
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun PnrStatusScreen(onMenuClick: () -> Unit) {
    var pnrNumber by remember { mutableStateOf("") }
    var uiState by remember { mutableStateOf<UiState>(UiState.Idle) }
    val coroutineScope = rememberCoroutineScope()

    fun fetchPnrStatus() {
        if (pnrNumber.isBlank() || pnrNumber.length != 10) {
            coroutineScope.launch { uiState = UiState.Error("Please enter a valid 10-digit PNR number.") }
            return
        }
        coroutineScope.launch {
            uiState = UiState.Loading
            val result = ApiClient.getPnrStatus(pnrNumber)
            result.onSuccess {
                uiState = UiState.PnrSuccess(it)
            }.onFailure {
                uiState = UiState.Error(it.message ?: "Failed to fetch PNR status.")
            }
        }
    }

    Scaffold(
        topBar = { Header(title = "PNR Status", onMenuClick = onMenuClick) },
        floatingActionButton = {
            if (uiState !is UiState.Loading) {
                FloatingActionButton(onClick = { fetchPnrStatus() }, shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary) {
                    Icon(Icons.Default.Search, contentDescription = "Check PNR Status", tint = Color.White)
                }
            }
        }
    ) { paddingValues ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Spacer(Modifier.height(16.dp)) }
            item {
                OutlinedTextField(
                    value = pnrNumber,
                    onValueChange = { if (it.length <= 10) pnrNumber = it.filter { c -> c.isDigit() } },
                    label = { Text("PNR Number") },
                    placeholder = { Text("Enter 10-digit PNR") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
            item {
                AnimatedContent(targetState = uiState, transitionSpec = { fadeIn(tween(300)) + slideInVertically(tween(300), initialOffsetY = { it / 4 }) with fadeOut(tween(300)) }, label = "") { state ->
                    PnrResultSection(state)
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Header(title: String, onMenuClick: () -> Unit) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = onMenuClick) { Icon(Icons.Default.Menu, contentDescription = "Menu") } },
        title = { Text(text = title, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurface) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background.copy(alpha = 0.9f))
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainInputForm(trainNumber: String, onTrainNumberChange: (String) -> Unit, selectedDate: String, onDateChange: (String) -> Unit, dateOptions: List<String>) {
    var isDropdownExpanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(value = trainNumber, onValueChange = onTrainNumberChange, label = { Text("Train Number") }, placeholder = { Text("e.g., 18233") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(modifier = Modifier.height(16.dp))
        ExposedDropdownMenuBox(expanded = isDropdownExpanded, onExpandedChange = { isDropdownExpanded = !isDropdownExpanded }) {
            OutlinedTextField(value = selectedDate, onValueChange = {}, readOnly = true, label = { Text("Departure Date") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = isDropdownExpanded) }, modifier = Modifier.fillMaxWidth().menuAnchor())
            ExposedDropdownMenu(expanded = isDropdownExpanded, onDismissRequest = { isDropdownExpanded = false }) {
                dateOptions.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onDateChange(option); isDropdownExpanded = false })
                }
            }
        }
    }
}

@Composable
fun ResultSection(uiState: UiState) {
    when (uiState) {
        is UiState.Idle -> IdlePrompt("Enter a train number to check its live status.", Icons.Default.Face)
        is UiState.Loading -> LoadingPlaceholder()
        is UiState.Error -> ErrorMessage(uiState.message)
        is UiState.Success -> StatusDetails(uiState.trainInfo, uiState.statusData)
        else -> {} // Should not happen in this context
    }
}

@Composable
fun PnrResultSection(uiState: UiState) {
    when (uiState) {
        is UiState.Idle -> IdlePrompt("Enter a PNR number to check its status.", Icons.Default.Face)
        is UiState.Loading -> LoadingPlaceholder()
        is UiState.Error -> ErrorMessage(uiState.message)
        is UiState.PnrSuccess -> PnrStatusDetails(uiState.pnrData)
        else -> {} // Should not happen in this context
    }
}

@Composable
fun IdlePrompt(message: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun ErrorMessage(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(16.dp))
}

@Composable
fun StatusDetails(trainInfo: TrainInfo, statusData: TrainStatusData) {
    val stations = statusData.stations
    val currentStationIndex = stations.indexOfFirst { it.stationCode == statusData.currentStation }
    val lastUpdatedStation = stations.getOrNull(currentStationIndex)
    val delayMinutes = remember(lastUpdatedStation) {
        if (lastUpdatedStation?.actualArrivalTime != null) {
            try {
                val scheduled = SimpleDateFormat("HH:mm", Locale.getDefault()).parse(lastUpdatedStation.arrivalTime)
                val actual = SimpleDateFormat("HH:mm", Locale.getDefault()).parse(lastUpdatedStation.actualArrivalTime)
                if (scheduled != null && actual != null) (actual.time - scheduled.time) / 60000 else 0L
            } catch (e: ParseException) { 0L }
        } else 0L
    }
    val totalDistance = stations.last().distance.toFloatOrNull() ?: 1f
    val currentDistance = lastUpdatedStation?.distance?.toFloatOrNull() ?: 0f
    val progress = (currentDistance / totalDistance).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        CurrentStatusCard(trainInfo, statusData, delayMinutes, progress, currentStationIndex)
        RouteInformationCard(stations, currentStationIndex)
    }
}

@Composable
fun PnrStatusDetails(data: PnrResponse) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        InfoCard {
            Text(data.trainName, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("PNR: ${data.pnrNo} (${data.chartStts})", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Divider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
            InfoRow("From:", "${data.stationFrom} (${data.departureDate})")
            InfoRow("To:", "${data.stationTo} (${data.arrivalDate})")
            InfoRow("Boarding:", data.boardingPoint)
            InfoRow("Class:", data.journeyClass)
        }
        InfoCard {
            Text("Passengers (${data.noOfPassenger})", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(modifier = Modifier.height(8.dp))
            data.passengerDetails.forEach { passenger ->
                PassengerRow(passenger)
            }
        }
    }
}

@Composable
fun CurrentStatusCard(trainInfo: TrainInfo, statusData: TrainStatusData, delayMinutes: Long, progress: Float, currentStationIndex: Int) {
    val stations = statusData.stations
    val lastStation = stations.getOrNull(currentStationIndex)
    val nextStation = stations.getOrNull(currentStationIndex + 1)
    val animatedProgress by animateFloatAsState(targetValue = progress, animationSpec = tween(1500, easing = LinearOutSlowInEasing), label = "")
    InfoCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = trainInfo.trainName, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(text = "${stations.first().stationName} → ${stations.last().stationName}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DelayStatusChip(delayMinutes)
        }
        Divider(modifier = Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = "Last: ${lastStation?.stationName ?: "N/A"}", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val nextText = if (nextStation != null) "Next: ${nextStation.stationName}" else "Destination Reached"
            Text(text = nextText, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.height(8.dp))
        TrainProgressBar(progress = animatedProgress)
        Spacer(modifier = Modifier.height(12.dp))
        Text(text = statusData.trainStatusMessage, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun DelayStatusChip(delayMinutes: Long) {
    val (text, color) = when {
        delayMinutes <= 5 -> "On Time" to AppTheme.OnTime
        else -> "Delayed by $delayMinutes min" to AppTheme.Delayed
    }
    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
fun TrainProgressBar(progress: Float) {
    val trainIconSize = 20.dp
    val trainIconSizePx = with(LocalDensity.current) { trainIconSize.toPx() }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)), contentAlignment = Alignment.CenterStart) {
        val progressBarWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        Box(modifier = Modifier.fillMaxWidth(progress).height(6.dp).clip(CircleShape).background(AppTheme.Progress))
        Box(modifier = Modifier.offset(x = with(LocalDensity.current) { (progress * progressBarWidthPx - trainIconSizePx / 2).toDp().coerceIn(0.dp, maxWidth - trainIconSize) }).background(MaterialTheme.colorScheme.surface, CircleShape).size(trainIconSize).border(2.dp, AppTheme.Progress, CircleShape))
    }
}

@Composable
fun RouteInformationCard(stations: List<Station>, currentStationIndex: Int) {
    InfoCard {
        Text("Route Information", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(modifier = Modifier.height(16.dp))
        stations.forEachIndexed { index, station ->
            val status = when {
                index < currentStationIndex -> TimelineNodeStatus.PASSED
                index == currentStationIndex -> TimelineNodeStatus.CURRENT
                else -> TimelineNodeStatus.UPCOMING
            }
            TimelineNode(station = station, status = status, isLastItem = index == stations.size - 1)
        }
    }
}

enum class TimelineNodeStatus { PASSED, CURRENT, UPCOMING }

@Composable
fun TimelineNode(station: Station, status: TimelineNodeStatus, isLastItem: Boolean) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(24.dp)) {
            Box(modifier = Modifier.size(if (status == TimelineNodeStatus.CURRENT) 16.dp else 12.dp).border(width = 2.dp, color = if (status == TimelineNodeStatus.UPCOMING) AppTheme.Upcoming else Color.Transparent, shape = CircleShape).background(color = when (status) { TimelineNodeStatus.PASSED -> AppTheme.Passed; TimelineNodeStatus.CURRENT -> AppTheme.Current; TimelineNodeStatus.UPCOMING -> Color.Transparent }, shape = CircleShape))
            if (!isLastItem) Box(modifier = Modifier.fillMaxHeight().width(2.dp).background(AppTheme.Upcoming))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Row(modifier = Modifier.fillMaxWidth().padding(bottom = if (!isLastItem) 24.dp else 0.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "${station.stationName} (${station.stationCode})", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(text = "Platform: ${station.expectedPlatform ?: "N/A"}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (station.actualArrivalTime != null) {
                    val isDelayed = try { SimpleDateFormat("HH:mm", Locale.getDefault()).parse(station.arrivalTime).let { s -> SimpleDateFormat("HH:mm", Locale.getDefault()).parse(station.actualArrivalTime).let { a -> (s != null && a != null) && (a.time > s.time) } } } catch (e: ParseException) { false }
                    Text(text = station.actualArrivalTime, fontWeight = FontWeight.Medium, color = if (isDelayed) AppTheme.Delayed else AppTheme.OnTime)
                    Text(text = station.arrivalTime, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), textDecoration = TextDecoration.LineThrough)
                } else {
                    Text(text = station.arrivalTime, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    Text(text = "Scheduled", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawerContent(currentScreen: Screen, onNavigate: (Screen) -> Unit) {
    ModalDrawerSheet {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Train Tracker", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Version 1.2", style = MaterialTheme.typography.bodySmall)
        }
        Divider()
        Spacer(Modifier.height(16.dp))
        NavigationDrawerItem(label = { Text("Live Status") }, selected = currentScreen is Screen.LiveStatus, onClick = { onNavigate(Screen.LiveStatus) }, icon = { Icon(Icons.Default.Face, contentDescription = "Live Status") })
        NavigationDrawerItem(label = { Text("PNR Status") }, selected = currentScreen is Screen.PnrStatus, onClick = { onNavigate(Screen.PnrStatus) }, icon = { Icon(Icons.Default.Face, contentDescription = "PNR Status") })
        NavigationDrawerItem(label = { Text("About Us") }, selected = currentScreen is Screen.AboutUs, onClick = { onNavigate(Screen.AboutUs) }, icon = { Icon(Icons.Default.Info, contentDescription = "About Us") })
    }
}

@Composable
fun LoadingPlaceholder() {
    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val alpha by infiniteTransition.animateFloat(initialValue = 0.5f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = tween(1000, easing = LinearEasing), repeatMode = RepeatMode.Reverse), label = "shimmer_alpha")
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(modifier = Modifier.fillMaxWidth().height(200.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f * alpha), RoundedCornerShape(16.dp)))
        Box(modifier = Modifier.fillMaxWidth().height(300.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f * alpha), RoundedCornerShape(16.dp)))
    }
}

// Helper Composables for PNR Screen
@Composable
fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        content = { Column(modifier = Modifier.padding(16.dp), content = content) }
    )
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(100.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun PassengerRow(passenger: PassengerDetailsDTO) {
    Column {
        Divider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${passenger.serialNo}.", modifier = Modifier.width(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(passenger.displayName, fontWeight = FontWeight.SemiBold)
                Text("${passenger.age} yrs, ${passenger.gender}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(passenger.seatStatus, fontWeight = FontWeight.Bold, color = if (passenger.seatStatus == "CNF") AppTheme.OnTime else AppTheme.Delayed)
                Text("${passenger.coachNo}, ${passenger.seatNo}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun getDateString(selection: String): String {
    val calendar = Calendar.getInstance()
    when (selection) {
        "Yesterday" -> calendar.add(Calendar.DAY_OF_YEAR, -1)
        "Tomorrow" -> calendar.add(Calendar.DAY_OF_YEAR, 1)
    }
    return SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(calendar.time)
}

// --- About Us Screen ---
@Composable
fun AboutUsScreen(onMenuClick: () -> Unit) {
    Scaffold(
        topBar = { Header(title = "About Us", onMenuClick = onMenuClick) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Icon(
                    imageVector = Icons.Filled.Face,
                    contentDescription = "App Logo",
                    modifier = Modifier.size(80.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Train Tracker",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Version 1.2",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                InfoCard {
                    Text(
                        text = "Welcome to Train Tracker, your reliable companion for Indian Railways travel. Our mission is to provide you with accurate, real-time information to make your journey smoother and more predictable.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
            item {
                InfoCard {
                    Text("Key Features", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(16.dp))
                    FeatureRow(icon = Icons.Default.Face, text = "Live Train Status: Track your train's exact location, delays, and expected arrival times.")
                    Spacer(modifier = Modifier.height(12.dp))
                    FeatureRow(icon = Icons.Default.Face, text = "PNR Status: Get instant updates on your PNR, including confirmation status and seat details.")
                }
            }
            item {
                InfoCard {
                    Text(
                        text = "We are dedicated to continuously improving the app and adding new features. Thank you for choosing Train Tracker for your travel needs.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
            item {
                Text(
                    text = "Made with ❤️ in India",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun FeatureRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}
