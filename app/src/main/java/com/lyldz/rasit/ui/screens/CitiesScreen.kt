package com.lyldz.rasit.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.ui.SearchState
import com.lyldz.rasit.ui.components.EmptyState
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.IconActionButton
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.SecondaryButton
import com.lyldz.rasit.ui.components.SectionTitle
import com.lyldz.rasit.ui.theme.LocalRasitPalette

@Composable
fun CitiesScreen(
    cities: List<SavedCity>,
    selectedCityId: String?,
    search: SearchState,
    locationBusy: Boolean,
    geoEnabled: Boolean,
    onQueryChange: (String) -> Unit,
    onAddCity: (SavedCity) -> Unit,
    onSelectCity: (SavedCity) -> Unit,
    onDeleteCity: (SavedCity) -> Unit,
    onMoveCity: (SavedCity, Int) -> Unit,
    onUseLocation: () -> Unit,
    onLocationDenied: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) onUseLocation() else onLocationDenied()
    }

    val onLocationClick: () -> Unit = {
        if (locationBusy) {
            Unit
        } else {
            val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (fine || coarse) {
                onUseLocation()
            } else {
                permissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            Text(
                text = "Şehirler",
                style = MaterialTheme.typography.titleLarge,
                color = palette.text,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)
            )
            OutlinedTextField(
                value = search.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                placeholder = { Text("Şehir ara", color = palette.muted) },
                leadingIcon = {
                    LineIcon(
                        kind = LineIconKind.SEARCH,
                        modifier = Modifier.size(20.dp),
                        tint = palette.muted
                    )
                },
                trailingIcon = {
                    if (search.query.isNotEmpty()) {
                        IconActionButton(
                            kind = LineIconKind.CLOSE,
                            contentDescription = "Aramayı temizle",
                            onClick = { onQueryChange("") },
                            tint = palette.muted
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface,
                    cursorColor = palette.accent,
                    focusedTextColor = palette.text,
                    unfocusedTextColor = palette.text,
                    focusedPlaceholderColor = palette.muted,
                    unfocusedPlaceholderColor = palette.muted
                )
            )
            Spacer(Modifier.height(12.dp))
            SecondaryButton(
                text = if (locationBusy) "Konum alınıyor..." else "Konumumu kullan",
                onClick = onLocationClick,
                enabled = !locationBusy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                leadingIcon = {
                    LineIcon(
                        kind = LineIconKind.LOCATION,
                        modifier = Modifier.size(18.dp),
                        tint = if (locationBusy) palette.muted else palette.accent
                    )
                }
            )
            Spacer(Modifier.height(12.dp))

            if (search.query.isNotBlank()) {
                SearchResults(
                    search = search,
                    savedIds = cities.map { it.id }.toSet(),
                    geoEnabled = geoEnabled,
                    onAddCity = onAddCity,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
            } else {
                SavedCitiesList(
                    cities = cities,
                    selectedCityId = selectedCityId,
                    locationBusy = locationBusy,
                    onSelectCity = onSelectCity,
                    onDeleteCity = onDeleteCity,
                    onMoveCity = onMoveCity,
                    onLocationClick = onLocationClick,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    search: SearchState,
    savedIds: Set<String>,
    geoEnabled: Boolean,
    onAddCity: (SavedCity) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp)
    ) {
        if (search.localResults.isNotEmpty()) {
            item(key = "local-title") {
                SectionTitle("Türkiye", modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            }
            items(search.localResults, key = { "local:${it.id}" }) { city ->
                SearchResultRow(
                    name = city.name,
                    region = turkeyRegion(city),
                    added = city.id in savedIds,
                    onAdd = { onAddCity(city.toSavedCity()) }
                )
                Hairline()
            }
        } else {
            item(key = "no-local") {
                Text(
                    text = "Türkiye listesinde sonuç yok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
            }
        }

        if (!geoEnabled) {
            item(key = "geo-disabled") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = "Yabancı şehir araması kapalı.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted
                    )
                    TextButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Ayarlar'dan aç",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.accent
                        )
                    }
                }
            }
        } else {
            item(key = "external-title") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionTitle("Yabancı şehirler", modifier = Modifier.weight(1f))
                    if (search.externalLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = palette.accent,
                            strokeWidth = 2.dp
                        )
                    }
                }
            }
            if (search.externalError != null) {
                item(key = "external-error") {
                    Text(
                        text = search.externalError,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.warn,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(search.externalResults, key = { "external:${it.id}" }) { city ->
                SearchResultRow(
                    name = city.name,
                    region = city.region,
                    added = city.id in savedIds,
                    onAdd = { onAddCity(city) }
                )
                Hairline()
            }
            if (!search.externalLoading && search.externalError == null &&
                search.externalResults.isEmpty() && search.localResults.isEmpty()
            ) {
                item(key = "external-empty") {
                    Text(
                        text = "Başka şehir bulunamadı.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.muted,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
            }
        }
    }
}

private fun turkeyRegion(city: TurkeyCity): String =
    if (city.isProvince) "Türkiye" else "${city.province}, Türkiye"

@Composable
private fun SearchResultRow(
    name: String,
    region: String,
    added: Boolean,
    onAdd: () -> Unit
) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (region.isNotBlank()) {
                Text(
                    text = region,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (added) {
            Text(
                text = "Eklendi",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
        } else {
            TextButton(
                onClick = onAdd,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Ekle",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent
                )
            }
        }
    }
}

@Composable
private fun SavedCitiesList(
    cities: List<SavedCity>,
    selectedCityId: String?,
    locationBusy: Boolean,
    onSelectCity: (SavedCity) -> Unit,
    onDeleteCity: (SavedCity) -> Unit,
    onMoveCity: (SavedCity, Int) -> Unit,
    onLocationClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    if (cities.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            EmptyState(
                title = "Kayıtlı şehir yok",
                message = "Şehir arayın veya konumunuzu kullanın.",
                actionText = if (locationBusy) "Konum alınıyor..." else "Konumumu kullan",
                onAction = onLocationClick
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)
    ) {
        item(key = "saved-title") {
            SectionTitle("Kayıtlı şehirler", modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
        }
        itemsIndexed(cities, key = { _, city -> city.id }) { index, city ->
            SavedCityRow(
                city = city,
                selected = city.id == selectedCityId,
                canMoveUp = index > 0,
                canMoveDown = index < cities.lastIndex,
                onClick = { onSelectCity(city) },
                onMoveUp = { onMoveCity(city, -1) },
                onMoveDown = { onMoveCity(city, 1) },
                onDelete = { onDeleteCity(city) }
            )
            if (index < cities.lastIndex) Hairline()
        }
    }
}

@Composable
private fun SavedCityRow(
    city: SavedCity,
    selected: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 4.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.border(1.dp, palette.accent, shape).background(palette.surface)
                else Modifier.background(Color.Transparent)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (city.isGps) {
                LineIcon(
                    kind = LineIconKind.LOCATION,
                    modifier = Modifier.size(18.dp),
                    tint = if (selected) palette.accent else palette.muted
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (selected) palette.accent else palette.border)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = city.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (selected) "${city.displayRegion} · Seçili" else city.displayRegion,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) palette.accent else palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconActionButton(
            kind = LineIconKind.UP,
            contentDescription = "${city.name} şehrini yukarı taşı",
            onClick = onMoveUp,
            enabled = canMoveUp,
            tint = palette.muted
        )
        IconActionButton(
            kind = LineIconKind.DOWN,
            contentDescription = "${city.name} şehrini aşağı taşı",
            onClick = onMoveDown,
            enabled = canMoveDown,
            tint = palette.muted
        )
        IconActionButton(
            kind = LineIconKind.DELETE,
            contentDescription = "${city.name} şehrini sil",
            onClick = onDelete,
            tint = palette.muted
        )
    }
}
