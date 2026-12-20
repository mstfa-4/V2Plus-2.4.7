package com.v2ray.ang.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.DialogFragment
import com.v2ray.ang.R

class WebViewDialogFragment : DialogFragment() {

    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.FullScreenDialog)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val url = requireArguments().getString(ARG_URL)
            ?: throw IllegalStateException("Missing WebView URL")
        val uri = Uri.parse(url)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty()) {
            "WebView URL must use HTTPS and include a host"
        }

        return WebView(requireContext()).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            webViewClient = WebViewClient()
            loadUrl(uri.toString())
        }.also { webView = it }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    override fun onDestroyView() {
        webView?.let { view ->
            view.stopLoading()
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        webView = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_URL = "url"

        fun newInstance(url: String) = WebViewDialogFragment().apply {
            arguments = Bundle().apply { putString(ARG_URL, url) }
        }
    }
}
