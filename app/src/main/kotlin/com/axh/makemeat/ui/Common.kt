package com.axh.makemeat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.axh.makemeat.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Bold MAKE, plain Meat: the same as MAKE Movies and MAKE Money. */
val appName: AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("MAKE") }
  append(" Meat")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
  title: AnnotatedString,
  onBack: (() -> Unit)? = null,
  actions: @Composable RowScope.() -> Unit = {},
  bottom: @Composable () -> Unit = {},
  content: LazyListScope.() -> Unit,
) {
  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(title, Modifier.semantics { heading() }) },
        navigationIcon = {
          if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), "Back") }
        },
        actions = actions,
      )
    },
    bottomBar = bottom,
  ) { inside ->
    LazyColumn(
      Modifier.fillMaxSize().padding(inside),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
      content = content,
    )
  }
}

@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, content: LazyListScope.() -> Unit) =
  Page(AnnotatedString(title), onBack, actions, bottom, content)

@Composable
fun Panel(title: String? = null, container: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable ColumnScope.() -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      if (title != null) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
      content()
    }
  }
}

/** Something that needs a decision, read out by a screen reader when it appears. */
@Composable
fun Attention(text: String, button: String? = null, onClick: () -> Unit = {}, second: @Composable RowScope.() -> Unit = {}) {
  Card(
    Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(text, style = MaterialTheme.typography.bodyLarge)
      if (button != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick) { Text(button) }; second() }
    }
  }
}

@Composable
fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
  Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp), enabled = enabled) {
    Text(text, style = MaterialTheme.typography.titleLarge)
  }
}

@Composable
fun Labelled(label: String, value: String) {
  Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, fontWeight = FontWeight.Medium)
  }
}

private val zone get() = ZoneId.systemDefault()
fun dateTime(at: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(Instant.ofEpochMilli(at).atZone(zone))
fun clockTime(at: Long): String = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(at).atZone(zone))
fun weight(grams: Int) = if (grams >= 1000) "%.1f kg".format(grams / 1000.0) else "$grams g"
