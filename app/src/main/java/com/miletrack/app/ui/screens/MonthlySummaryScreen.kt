package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Intent
import androidx.core.content.FileProvider
import com.miletrack.app.data.MonthSummary
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlySummaryScreen() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val month = remember { YearMonth.now() }
    var summary by remember { mutableStateOf<MonthSummary?>(null) }

    LaunchedEffect(month) {
        summary = container.repository.monthSummary(month)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Monthly summary") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            val s = summary
            if (s == null) {
                Text("Loading…")
            } else {
                Text(s.month.toString(), style = MaterialTheme.typography.titleLarge)
                Text("${s.driveCount} drives")
                Text("Personal: %.2f mi".format(s.personalMiles))
                Text("Business: %.2f mi".format(s.businessMiles))
                Text("Volunteer: %.2f mi".format(s.volunteerMiles))
                Text("Unclassified: %.2f mi".format(s.unclassifiedMiles))
                Text("Business deduction estimate: $%.2f".format(s.deductionEstimate))
                if (s.volunteerMiles > 0.0) {
                    Text("Volunteer (charitable) deduction estimate: $%.2f".format(s.volunteerDeductionEstimate))
                }
                Button(
                    onClick = {
                        scope.launch {
                            val zone = java.time.ZoneId.systemDefault()
                            val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                            val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                            val csv = container.repository.exportCsv(from, to)
                            val file = File(context.cacheDir, "localmiles-${month}.csv")
                            file.writeText(csv)
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Export CSV"))
                        }
                    },
                    modifier = Modifier.padding(top = 16.dp),
                ) { Text("Export month CSV") }
            }
        }
    }
}