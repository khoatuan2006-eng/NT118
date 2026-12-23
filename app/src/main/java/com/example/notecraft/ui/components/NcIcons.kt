package com.example.notecraft.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Bộ icon dùng chung của NoteCraft: chỉ lấy Material Symbols kiểu Rounded để nét vẽ, độ dày
 * và bo góc đồng nhất trên mọi màn hình. Thêm icon mới vào đây thay vì vẽ tay hay dùng emoji.
 */
object NcIcons {
    // Ghi chú & thư mục
    val Notes: ImageVector get() = Icons.Rounded.Description
    val Folder: ImageVector get() = Icons.Rounded.Folder
    val FolderOpen: ImageVector get() = Icons.Rounded.FolderOpen
    val FolderAdd: ImageVector get() = Icons.Rounded.CreateNewFolder
    val ViewList: ImageVector get() = Icons.AutoMirrored.Rounded.ViewList
    val ViewGrid: ImageVector get() = Icons.Rounded.GridView
    val Reminder: ImageVector get() = Icons.Rounded.Notifications
    val UploadFile: ImageVector get() = Icons.Rounded.UploadFile

    // Thanh công cụ soạn thảo
    val Undo: ImageVector get() = Icons.AutoMirrored.Rounded.Undo
    val Redo: ImageVector get() = Icons.AutoMirrored.Rounded.Redo
    val Formula: ImageVector get() = Icons.Rounded.Functions
    val Camera: ImageVector get() = Icons.Rounded.PhotoCamera
    val Diagram: ImageVector get() = Icons.Rounded.AccountTree
    val Mic: ImageVector get() = Icons.Rounded.Mic
    val Record: ImageVector get() = Icons.Rounded.RadioButtonChecked
    val Heading: ImageVector get() = Icons.Rounded.Title
    val Bold: ImageVector get() = Icons.Rounded.FormatBold
    val Italic: ImageVector get() = Icons.Rounded.FormatItalic
    val Strike: ImageVector get() = Icons.Rounded.FormatStrikethrough
    val Link: ImageVector get() = Icons.Rounded.Link
    val Bullet: ImageVector get() = Icons.AutoMirrored.Rounded.FormatListBulleted
    val Numbered: ImageVector get() = Icons.Rounded.FormatListNumbered
    val Checklist: ImageVector get() = Icons.Rounded.Checklist
    val Quote: ImageVector get() = Icons.Rounded.FormatQuote
    val Code: ImageVector get() = Icons.Rounded.Code
    val Table: ImageVector get() = Icons.Rounded.TableChart
    val Divider: ImageVector get() = Icons.Rounded.HorizontalRule

    // Trợ lý: hỏi đáp về ghi chú, và thư ký tổng hợp buổi
    val Assistant: ImageVector get() = Icons.Rounded.QuestionAnswer
    val Agent: ImageVector get() = Icons.Rounded.AutoAwesome
    val Summary: ImageVector get() = Icons.Rounded.Summarize
    val Compare: ImageVector get() = Icons.Rounded.CompareArrows

    // Phòng nhóm & quyền chia sẻ
    val People: ImageVector get() = Icons.Rounded.Groups
    val Private: ImageVector get() = Icons.Rounded.Lock
    val Knowledge: ImageVector get() = Icons.Rounded.MenuBook

    // Trạng thái
    val Synced: ImageVector get() = Icons.Rounded.CloudDone
    val Unsynced: ImageVector get() = Icons.Rounded.CloudUpload
    val Offline: ImageVector get() = Icons.Rounded.CloudOff
    val Warning: ImageVector get() = Icons.Rounded.WarningAmber
    val Done: ImageVector get() = Icons.Rounded.CheckCircle
    val Info: ImageVector get() = Icons.Rounded.Info
}
