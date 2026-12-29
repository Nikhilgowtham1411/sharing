package com.nikhilgowtham.linkshare

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var treeUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
        }
        val title = TextView(this).apply { text = "LinkShare"; textSize = 28f }
        status = TextView(this).apply { text = "Choose a folder to browse real phone storage."; textSize = 15f }
        val choose = Button(this).apply {
            text = "Choose phone folder"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                startActivityForResult(intent, REQUEST_TREE)
            }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(title)
        root.addView(status)
        root.addView(choose)
        root.addView(list)
        setContentView(root)
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_TREE || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        val granted = (data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        contentResolver.takePersistableUriPermission(uri, granted)
        treeUri = uri
        showChildren(uri)
    }

    private fun showChildren(parent: Uri) {
        list.removeAllViews()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        contentResolver.query(children, projection, null, null, DocumentsContract.Document.COLUMN_DISPLAY_NAME)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val typeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idCol)
                val name = cursor.getString(nameCol) ?: "(unnamed)"
                val directory = cursor.getString(typeCol) == DocumentsContract.Document.MIME_TYPE_DIR
                val row = Button(this).apply {
                    text = (if (directory) "📁  " else "📄  ") + name
                    isAllCaps = false
                    isEnabled = directory
                    setOnClickListener { showChildren(DocumentsContract.buildDocumentUriUsingTree(parent, id)) }
                }
                list.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        status.text = "Reading actual Android storage via Android's document access permission."
    }

    companion object { private const val REQUEST_TREE = 41 }
}
