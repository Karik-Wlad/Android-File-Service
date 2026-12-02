package com.example.videoreminder // Твой пакет!

import android.app.Activity
//import android.graphics.Color
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.videoreminder.ui.theme.VideoReminderTheme
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import java.io.InputStream
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import okio.source

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VideoReminderTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    FileScreen()
                }
            }
        }
    }
}
data class UserItem(
    val id: Int,
    val googleId: String,
    val email: String,
    val name: String
)
@Composable
fun FileScreen() {
    var shareAsEditor by remember { mutableStateOf(false) }
    var sharedUsersList by remember { mutableStateOf<List<AccessUser>>(emptyList()) }
    var isLoadingAccess by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var shareFileId by remember { mutableStateOf<Int?>(null) }
    var shareEmailText by remember { mutableStateOf("") }
    var expiryDays by remember { mutableStateOf("0") }
    var expiryHours by remember { mutableStateOf("0") }
    var expiryMinutes by remember { mutableStateOf("0") }
    var statusText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var currentUserId by rememberSaveable { mutableStateOf(0) } // По умолчанию 0
    // Базовый URL нашего сервера
    val serverUrl = "https://fileserviceapi.onrender.com/api/files"
    val client = OkHttpClient.Builder()
        .connectTimeout(2, java.util.concurrent.TimeUnit.MINUTES)
        .writeTimeout(2, java.util.concurrent.TimeUnit.MINUTES)
        .readTimeout(2, java.util.concurrent.TimeUnit.MINUTES)
        .build()
    var loggedInUser by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }

    var fileList by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }



    /////////////////////////////////////////////////////////////////////////////////////////////
    // Функция для загрузки списка файлов с сервера
    /////////////////////////////////////////////////////////////////////////////////////////////

    fun fetchFiles() {
        if (currentUserId == 0) {
            fileList = emptyList()
            return
        }
        coroutineScope.launch(Dispatchers.IO) {
            fileList = emptyList()
            try {
                val request = Request.Builder()
                    .url("$serverUrl/user/$currentUserId")
                    .addHeader("bypass-tunnel-reminder", "true")
                    .build()
                val response = client.newCall(request).execute()

                if (response.isSuccessful) {
                    val json = response.body?.string()
                    val listType = object : TypeToken<List<FileItem>>() {}.type
                    val files = Gson().fromJson<List<FileItem>>(json, listType)
                    fileList = files
                }
            } catch (e: Exception) {
                statusText = "Ошибка загрузки списка: ${e.message}"
            }
        }
    }

    /////////////////////////////////////////////////////////////////////////////////////////////
    // Функция загрузки списка доступа
    /////////////////////////////////////////////////////////////////////////////////////////////

    fun fetchSharedUsers(fileId: Int) {
        isLoadingAccess = true
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url("$serverUrl/$fileId/access").build()
                val response = client.newCall(request).execute()
                if (response.isSuccessful) {
                    val json = response.body?.string()
                    val type = object : TypeToken<List<AccessUser>>() {}.type
                    val users = Gson().fromJson<List<AccessUser>>(json, type)
                    withContext(Dispatchers.Main) { sharedUsersList = users }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { statusText = "Ошибка загрузки доступа: ${e.message}" }
            } finally {
                withContext(Dispatchers.Main) { isLoadingAccess = false }
            }
        }
    }

    /////////////////////////////////////////////////////////////////////////////////////////////
    // --- СКАЧИВАНИЕ ФАЙЛА ---
    /////////////////////////////////////////////////////////////////////////////////////////////

    fun downloadFile(
        context: android.content.Context,
        client: OkHttpClient,
        serverUrl: String,
        file: FileItem,
        coroutineScope: kotlinx.coroutines.CoroutineScope,
        onStatusUpdate: (String) -> Unit
    ) {
        onStatusUpdate("Скачивание ${file.filename}...")

        coroutineScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("$serverUrl/download-by-id/${file.id}")
                    .addHeader("bypass-tunnel-reminder", "true")
                    .build()

                val response = client.newCall(request).execute()

                if (response.isSuccessful) {
                    val inputStream = response.body?.byteStream()

                    if (inputStream != null) {
                        // ПРОВЕРКА ВЕРСИИ ANDROID
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            // Для Android 10 и выше используем MediaStore
                            val values = android.content.ContentValues().apply {
                                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, file.filename)
                                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, file.fileType)
                                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
                            }
                            val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)

                            if (uri != null) {
                                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                                    inputStream.copyTo(outputStream)
                                }
                            }
                        } else {
                            // Для старых версий Android (API < 29) пишем напрямую в папку
                            val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                            val fileObj = java.io.File(downloadDir, file.filename)
                            java.io.FileOutputStream(fileObj).use { outputStream ->
                                inputStream.copyTo(outputStream)
                            }
                        }

                        onStatusUpdate("Успешно скачано в Загрузки: ${file.filename}")
                    }
                } else {
                    onStatusUpdate("Ошибка сервера при скачивании: ${response.code}")
                }
            } catch (e: Exception) {
                onStatusUpdate("Ошибка скачивания: ${e.message}")
            }
        }
    }

    /////////////////////////////////////////////////////////////////////////////////////////////
    // --- НАСТРОЙКА GOOGLE ВХОДА ---
    /////////////////////////////////////////////////////////////////////////////////////////////

    // userId = 1
    // user/1
    //fetchFiles



    val googleSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val account = task.getResult(ApiException::class.java)
                val email = account?.email ?: ""
// Если ID пустой, используем email (он уникален для каждого аккаунта)
                val googleId = account?.id ?: email
                val name = account?.displayName ?: "User"

                statusText = "Отправка данных на сервер..."

                // Отправляем данные на наш C# сервер
                coroutineScope.launch(Dispatchers.IO) {
                    try {
                        val json = "{\"googleId\":\"$googleId\",\"email\":\"$email\",\"name\":\"$name\"}"
                        val requestBody = RequestBody.create("application/json".toMediaTypeOrNull(), json)

                        val request = Request.Builder()
                            .url("https://fileserviceapi.onrender.com/api/users/login")/////////////////////// ВОООТ ООООН
                            .addHeader("bypass-tunnel-reminder", "true")
                            .post(requestBody)
                            .build()

                        val response = client.newCall(request).execute()
                        if (response.isSuccessful) {
                            val responseJson = response.body?.string()
                            val user = Gson().fromJson(responseJson, UserItem::class.java)

                            withContext(Dispatchers.Main) { // <-- ОБЯЗАТЕЛЬНО ДОЛЖНО БЫТЬ ЭТО
                                currentUserId = user.id
                                loggedInUser = user.email
                                statusText = "Успешный вход! Ваш ID: ${user.id}" // <-- Должно вывести 4 или 5
                                fetchFiles()
                            }
                        } else {
                            statusText = "Ошибка сервера при входе: ${response.code}"
                        }
                    } catch (e: Exception) {
                        statusText = "Ошибка сети: ${e.message}"
                    }
                }
            } catch (e: ApiException) {
                statusText = "Ошибка входа: ${e.message}"
            }
        }
    }



    /////////////////////////////////////////////////////////////////////////////////////////////
    // Настраиваем OkHttp на долгие запросы (до 2 минут) файловый сервис
    /////////////////////////////////////////////////////////////////////////////////////////////

//Отправить



    // Загружаем список при запуске экрана
    LaunchedEffect(Unit) {
        fetchFiles()
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> selectedFileUri = uri }

    Column( modifier = Modifier
        .fillMaxSize()
        .safeDrawingPadding() // <--- ДОБАВЛЯЕМ ЭТУ СТРОЧКУ
        .padding(16.dp)) {
        Text("Файловый сервис", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(16.dp))

        // --- БЛОК АВТОРИЗАЦИИ ---
        if (loggedInUser == null) {
            Text("Вы не авторизованы", color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .build()
                val client = GoogleSignIn.getClient(context, gso)
                googleSignInLauncher.launch(client.signInIntent)
            }) {
                Text("Войти через Google")
            }
        } else {
            Text("Вы вошли как: $loggedInUser", color = MaterialTheme.colorScheme.primary)
            Button(onClick = {
                val gso =
                    GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail()
                        .build()
                GoogleSignIn.getClient(context, gso).signOut()

                // Очищаем всё при выходе!
                loggedInUser = null
                currentUserId = 0
                fileList = emptyList() // Очищаем список файлов на экране
                statusText = "Вы вышли из аккаунта"
            }) {
                Text("Выйти")
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Divider()
        Spacer(modifier = Modifier.height(16.dp))

        if (loggedInUser != null) {
            /////////////////////////////////////////////////////////////////////////////////////////////
            // --- ВРЕМЯ ЖИЗНИ ---
            /////////////////////////////////////////////////////////////////////////////////////////////

            // Текст про ограничение
            Text(
                "Максимальный размер файла: 50 МБ",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "Время жизни файла (все нули = бессрочно):",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = expiryDays,
                    onValueChange = { expiryDays = it.filter { char -> char.isDigit() } },
                    label = { Text("Дней") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = expiryHours,
                    onValueChange = { expiryHours = it.filter { char -> char.isDigit() } },
                    label = { Text("Часов") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = expiryMinutes,
                    onValueChange = { expiryMinutes = it.filter { char -> char.isDigit() } },
                    label = { Text("Минут") },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            /////////////////////////////////////////////////////////////////////////////////////////////
            // --- БЛОК ЗАГРУЗКИ ---
            /////////////////////////////////////////////////////////////////////////////////////////////


            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { filePickerLauncher.launch("*/*") }, enabled = !isLoading) {
                    Text("Выбрать файл")
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (selectedFileUri != null) {
                    Button(
                        onClick = {
                            isLoading = true
                            statusText = "Загрузка..."
                            coroutineScope.launch(Dispatchers.IO) {
                                try {
                                    val inputStream: InputStream? =
                                        context.contentResolver.openInputStream(selectedFileUri!!)

                                    // ИЗМЕНЕНИЕ: Проверяем не байты, а сам поток (inputStream)
                                    if (inputStream != null) {
                                        val mimeType =
                                            context.contentResolver.getType(selectedFileUri!!)
                                                ?: "application/octet-stream"
                                        var realFileName = "unknown_file"
                                        context.contentResolver.query(
                                            selectedFileUri!!,
                                            null,
                                            null,
                                            null,
                                            null
                                        )?.use { cursor ->
                                            val nameIndex =
                                                cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                            if (cursor.moveToFirst()) realFileName =
                                                cursor.getString(nameIndex)
                                        }

                                        // Вычисляем точную дату окончания (осталось без изменений)
                                        val days = expiryDays.toIntOrNull() ?: 0
                                        val hours = expiryHours.toIntOrNull() ?: 0
                                        val minutes = expiryMinutes.toIntOrNull() ?: 0

                                        var expiresAtStr = ""
                                        if (days > 0 || hours > 0 || minutes > 0) {
                                            val calendar = java.util.Calendar.getInstance()
                                            calendar.add(java.util.Calendar.DAY_OF_YEAR, days)
                                            calendar.add(java.util.Calendar.HOUR_OF_DAY, hours)
                                            calendar.add(java.util.Calendar.MINUTE, minutes)

                                            val format = java.text.SimpleDateFormat(
                                                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                                                java.util.Locale.US
                                            )
                                            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
                                            expiresAtStr = format.format(calendar.time)
                                        }

                                        // Получаем точный размер файла для Android
                                        val fileSize = context.contentResolver.openFileDescriptor(selectedFileUri!!, "r")?.statSize ?: 0L

                                        val fileRequestBody = object : RequestBody() {
                                            override fun contentType() = mimeType.toMediaTypeOrNull()

                                            // ГОВОРИМ ANDROID, СКОЛЬКО ВЕСИТ ФАЙЛ
                                            override fun contentLength(): Long = fileSize

                                            override fun writeTo(sink: okio.BufferedSink) {
                                                inputStream.source().use { source ->
                                                    sink.writeAll(source)
                                                }
                                            }
                                        }

                                        val bodyBuilder = MultipartBody.Builder()
                                            .setType(MultipartBody.FORM)
                                            .addFormDataPart("userId", currentUserId.toString())
                                            .addFormDataPart("file", realFileName, fileRequestBody) // <-- Используем поток

                                        // Добавляем дату только если она есть (не бессрочно)
                                        if (expiresAtStr.isNotEmpty()) {
                                            bodyBuilder.addFormDataPart("expiresAt", expiresAtStr)
                                        }

                                        val requestBody = bodyBuilder.build()

                                        val request = Request.Builder()
                                            .url("$serverUrl/upload")
                                            .addHeader("bypass-tunnel-reminder", "true")
                                            .post(requestBody)
                                            .build()
                                        val response = client.newCall(request).execute()

                                        withContext(Dispatchers.Main) {
                                            statusText =
                                                if (response.isSuccessful) "Успешно загружено!" else "Ошибка: ${response.code}"
                                            selectedFileUri = null
                                            fetchFiles() // Обновляем список после загрузки
                                        }
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) { statusText = "Ошибка: ${e.message}" }
                                } finally {
                                    withContext(Dispatchers.Main) { isLoading = false }
                                }
                            }
                        },
                        enabled = !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Text("Отправить")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            if (statusText.isNotEmpty()) Text(statusText, color = MaterialTheme.colorScheme.primary)

            Spacer(modifier = Modifier.height(16.dp))
            Divider()
            Spacer(modifier = Modifier.height(16.dp))

            // --- СПИСОК ФАЙЛОВ ---
/////////////////////////////////////////////////////////////////////////////////////////////
            //кнопка обновления списка файлов
            /////////////////////////////////////////////////////////////////////////////////////////////Мои файлы на сервере

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Мои файлы на сервере:", style = MaterialTheme.typography.titleMedium)

                // Кнопка обновления
                IconButton(
                    onClick = { fetchFiles() },
                    enabled = !isLoading // Блокируем, если уже идет загрузка
                ) {
                    if (isLoading) {
                        // Если идет загрузка, показываем маленький крутящийся индикатор
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        // Иначе показываем стрелочку
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Обновить список"
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            if (fileList.isEmpty()) {
                Text("Список пуст. Загрузите что-нибудь!")
            } else {
                LazyColumn {
                    items(fileList) { file ->
                        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.filename, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "ID: ${file.id} | ${file.sizeBytes / 1024} КБ",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                // Группируем кнопки в ряд
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Кнопка СКАЧАТЬ (доступна всегда)
                                    TextButton(onClick = {
                                        downloadFile(context, client, serverUrl, file, coroutineScope) { status -> statusText = status }
                                    }) {
                                        Text("Скачать", fontSize = MaterialTheme.typography.bodySmall.fontSize)
                                    }

                                    // Кнопка ДОСТУП (только если есть права на редактирование)
                                    if (file.canEdit) {
                                        TextButton(onClick = {
                                            shareFileId = file.id
                                            shareEmailText = ""
                                            fetchSharedUsers(file.id)
                                            showShareDialog = true
                                        }) {
                                            Text("Доступ", fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }

                                    // Кнопка УДАЛИТЬ (только если есть права на редактирование)
                                    if (file.canEdit) {
                                        TextButton(onClick = {
                                            coroutineScope.launch(Dispatchers.IO) {
                                                try {
                                                    // ОБРАТИ ВНИМАНИЕ: Добавили /user/$currentUserId в URL
                                                    val request = Request.Builder().url("$serverUrl/${file.id}/user/$currentUserId")
                                                        .delete().build()
                                                    val response = client.newCall(request).execute()

                                                    withContext(Dispatchers.Main) {
                                                        if (response.isSuccessful) {
                                                            fetchFiles()
                                                        } else {
                                                            statusText = "Ошибка удаления: нет прав"
                                                        }
                                                    }
                                                } catch (e: Exception) {
                                                    withContext(Dispatchers.Main) { statusText = "Ошибка сети" }
                                                }
                                            }
                                        }) {
                                            Text("Удалить", fontSize = MaterialTheme.typography.bodySmall.fontSize, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }


        } else {
            Text(
                "Пожалуйста, войдите в аккаунт, чтобы управлять файлами",
                textAlign = TextAlign.Center
            )
        }


        //////////////////////////////////////////////////////////////////////////
        // Доступ к файлу
        //////////////////////////////////////////////////////////////////////////
        if (showShareDialog) {
            AlertDialog(
                onDismissRequest = { showShareDialog = false },
                title = { Text("Доступ к файлу") },
                text = {
                    Column {
                        Text(
                            "Кому открыт доступ:",
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))

                        // Блок отображения списка
                        if (isLoadingAccess) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp).align(Alignment.CenterHorizontally)
                            )
                        } else if (sharedUsersList.isEmpty()) {
                            Text(
                                "Пока никому.",
                                color = Color.Gray,
                                fontSize = MaterialTheme.typography.bodySmall.fontSize
                            )
                        } else {
                            // Показываем список в ограниченном по высоте блоке
                            Column(modifier = Modifier.heightIn(max = 150.dp)) {
                                LazyColumn {
                                    // Фильтруем список, чтобы не показывать самого себя
                                    items(sharedUsersList.filter { it.email != loggedInUser }) { user ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(user.email, fontSize = MaterialTheme.typography.bodySmall.fontSize, modifier = Modifier.weight(1f))

                                            // Кнопка отзыва доступа (показываем только владельцу или редактору)
                                            IconButton(
                                                onClick = {
                                                    coroutineScope.launch(Dispatchers.IO) {
                                                        try {
                                                            val request = Request.Builder()
                                                                .url("$serverUrl/${shareFileId}/access/${user.userId}")
                                                                .delete().build()
                                                            client.newCall(request).execute()
                                                            fetchSharedUsers(shareFileId!!)
                                                        } catch (e: Exception) {}
                                                    }
                                                },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(Icons.Default.Close, contentDescription = "Отозвать", tint = Color.Red)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Divider(modifier = Modifier.padding(vertical = 8.dp))

                        Text(
                            "Добавить доступ:",
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = shareEmailText,
                            onValueChange = { shareEmailText = it },
                            label = { Text("Email пользователя") },
                            singleLine = true
                        )
                        // Выбор прав доступа
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = shareAsEditor,
                                onCheckedChange = { shareAsEditor = it }
                            )
                            Text("Разрешить редактирование", fontSize = MaterialTheme.typography.bodySmall.fontSize)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (shareEmailText.isNotEmpty() && shareFileId != null) {
                                // Отправляем запрос на сервер
                                coroutineScope.launch(Dispatchers.IO) {
                                    try {
                                        val json = "{\"fileId\":${shareFileId}, \"targetEmail\":\"${shareEmailText}\", \"canEdit\":${shareAsEditor}}"
                                        val requestBody = RequestBody.create(
                                            "application/json".toMediaTypeOrNull(),
                                            json
                                        )

                                        val request = Request.Builder()
                                            .url("$serverUrl/share")
                                            .post(requestBody)
                                            .build()

                                        val response = client.newCall(request).execute()

                                        withContext(Dispatchers.Main) {
                                            if (response.isSuccessful) {
                                                statusText = "Доступ предоставлен: $shareEmailText"
                                                shareEmailText = ""
                                                fetchSharedUsers(shareFileId!!) // Обновляем список сразу после добавления!
                                            } else {
                                                statusText = "Ошибка: ${response.body?.string()}"
                                            }
                                        }
                                    } catch (e: Exception) {
                                        withContext(Dispatchers.Main) {
                                            statusText = "Ошибка сети: ${e.message}"
                                        }
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Добавить")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showShareDialog = false }) { Text("Закрыть") }
                }
            )
        }
    }
}