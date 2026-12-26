package com.example.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import com.example.ui.theme.RelaxiaLayout

@Composable
internal fun ConversationSearchField(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(
        value=query, onValueChange=onQuery,
        modifier=Modifier.fillMaxWidth().padding(horizontal=RelaxiaLayout.pageInset),
        label={Text("الاسم الظاهر أو رقم الحساب")}, singleLine=true,
        leadingIcon={Icon(Icons.Rounded.Search,null)},
        trailingIcon=if(query.isNotEmpty()) ({IconButton(onClick={onQuery("")}){Icon(Icons.Rounded.Close,"مسح البحث")}}) else null,
        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
        shape=MaterialTheme.shapes.medium
    )
}
