package org.opira.mobile.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.navigation.NavController
import compose.icons.FeatherIcons
import compose.icons.feathericons.Camera
import compose.icons.feathericons.Check
import compose.icons.feathericons.Home
import compose.icons.feathericons.Image
import compose.icons.feathericons.Info
import compose.icons.feathericons.Mail
import compose.icons.feathericons.Phone
import compose.icons.feathericons.User
import org.koin.compose.viewmodel.koinViewModel
import org.opira.mobile.components.InfoSection
import org.opira.mobile.components.ProfileGlassHeroHeader
import org.opira.mobile.components.ProfileInputField
import org.opira.mobile.components.ProfileInputFieldConfig
import org.opira.mobile.components.bar.GlassIconButton
import org.opira.mobile.components.bar.OpiraDetailTopBar
import org.opira.mobile.components.text.FieldErrorMessage
import org.opira.mobile.platform.rememberImagePicker
import org.opira.mobile.presentation.AccountViewModel
import org.opira.mobile.presentation.EditProfileEffect
import org.opira.mobile.presentation.EditProfileIntent
import org.opira.mobile.presentation.EditProfileViewModel
import org.opira.mobile.theme.Dimens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    navController: NavController,
    viewModel: EditProfileViewModel = koinViewModel(),
    accountViewModel: AccountViewModel = koinViewModel(),
) {
    val user by accountViewModel.userProfile.collectAsState()
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                EditProfileEffect.ProfileSaved -> navController.popBackStack()
            }
        }
    }

    var showPickerSheet by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val imagePicker = rememberImagePicker(onResult = { bytes ->
        bytes?.let { viewModel.onIntent(EditProfileIntent.SelectPicture(it)) }
        showPickerSheet = false
    })

    Scaffold(
        topBar = {
            OpiraDetailTopBar(
                title = "Edit Profile",
                onBack = { navController.popBackStack() },
                actions = {
                    if (uiState.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = Dimens.sm).size(Dimens.iconSizeMedium),
                            strokeWidth = Dimens.xxs,
                        )
                    } else {
                        GlassIconButton(
                            icon = FeatherIcons.Check,
                            contentDescription = "Save",
                            onClick = { viewModel.onIntent(EditProfileIntent.SaveProfile) },
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Dimens.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val avatarModel: Any? = uiState.pendingPicture ?: user?.picture
            val displayName = listOf(uiState.firstName, uiState.lastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { uiState.username.ifBlank { "Edit Profile" } }

            ProfileGlassHeroHeader(
                avatarModel = avatarModel,
                displayName = displayName,
                subtitle = "Tap avatar to update profile picture",
                roleBadge = user?.roles?.firstOrNull(),
                onAvatarClick = { showPickerSheet = true },
            )

            if (showPickerSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showPickerSheet = false },
                    sheetState = sheetState,
                ) {
                    Column(modifier = Modifier.padding(bottom = Dimens.md)) {
                        PickerSheetRow(
                            label = "Take Photo",
                            icon = FeatherIcons.Camera,
                            onClick = {
                                showPickerSheet = false
                                imagePicker.takePhoto()
                            },
                        )
                        PickerSheetRow(
                            label = "Choose from Gallery",
                            icon = FeatherIcons.Image,
                            onClick = {
                                showPickerSheet = false
                                imagePicker.pickFromGallery()
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(Dimens.lg))

            uiState.errorMessage?.let {
                FieldErrorMessage(it)
                Spacer(modifier = Modifier.height(Dimens.md))
            }

            InfoSection(title = "Personal Details") {
                ProfileInputField(
                    value = uiState.firstName,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdateFirstName(it)) },
                    label = "First Name",
                    icon = FeatherIcons.User,
                    config = ProfileInputFieldConfig(
                        isError = uiState.firstNameError != null,
                        errorMessage = uiState.firstNameError,
                    ),
                )
                ProfileInputField(
                    value = uiState.lastName,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdateLastName(it)) },
                    label = "Last Name",
                    icon = FeatherIcons.User,
                    config = ProfileInputFieldConfig(
                        isError = uiState.lastNameError != null,
                        errorMessage = uiState.lastNameError,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(Dimens.md))

            InfoSection(title = "Identity") {
                ProfileInputField(
                    value = uiState.username,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdateUsername(it)) },
                    label = "Username",
                    icon = FeatherIcons.Info,
                    config = ProfileInputFieldConfig(
                        isError = uiState.usernameError != null,
                        errorMessage = uiState.usernameError,
                    ),
                )
                ProfileInputField(
                    value = uiState.email,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdateEmail(it)) },
                    label = "Email Address",
                    icon = FeatherIcons.Mail,
                    config = ProfileInputFieldConfig(
                        keyboardType = KeyboardType.Email,
                        isError = uiState.emailError != null,
                        errorMessage = uiState.emailError,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(Dimens.md))

            InfoSection(title = "Contact & Location") {
                ProfileInputField(
                    value = uiState.phoneNumber,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdatePhoneNumber(it)) },
                    label = "Phone Number",
                    icon = FeatherIcons.Phone,
                    config = ProfileInputFieldConfig(
                        keyboardType = KeyboardType.Phone,
                        isError = uiState.phoneNumberError != null,
                        errorMessage = uiState.phoneNumberError,
                    ),
                )
                ProfileInputField(
                    value = uiState.address,
                    onValueChange = { viewModel.onIntent(EditProfileIntent.UpdateAddress(it)) },
                    label = "Residential Address",
                    icon = FeatherIcons.Home,
                    config = ProfileInputFieldConfig(
                        imeAction = ImeAction.Done,
                        isError = uiState.addressError != null,
                        errorMessage = uiState.addressError,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(Dimens.xl))
        }
    }
}

@Composable
private fun PickerSheetRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.md, vertical = Dimens.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(Dimens.iconSizeMedium),
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.size(Dimens.md))
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}
