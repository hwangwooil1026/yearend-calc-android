package com.openhandworld.yearendcalc

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var adView: AdView

    // 전면 광고(Interstitial) 상태
    private var interstitialAd: InterstitialAd? = null
    private var lastInterstitialShownAt = 0L
    private var interstitialShownCount = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // AdMob 초기화 (앱 ID는 AndroidManifest + strings.xml에서 관리)
        MobileAds.initialize(this) { }

        webView = findViewById(R.id.webView)
        adView = findViewById(R.id.adView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            textZoom = 100
        }

        // 「환급액 계산하기」 버튼 등에서 전면 광고를 요청할 때 쓰는 브리지
        webView.addJavascriptInterface(WebAppInterface(), "AndroidApp")

        webView.webViewClient = object : WebViewClient() {
            // assets 안의 페이지(file:)만 WebView에서 열고,
            // 외부 링크(티스토리 등)는 모두 휴대폰 기본 외부 브라우저(크롬 등)로 넘깁니다.
            // (애드센스/애드몹 무효 트래픽 정책을 막기 위해 WebView 안에서 외부 사이트를 열지 않음)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return handleUrl(request.url)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return handleUrl(Uri.parse(url))
            }
        }

        webView.loadUrl("file:///android_asset/index.html")

        // 하단 배너 광고 (strings.xml의 banner_ad_unit_id)
        adView.loadAd(AdRequest.Builder().build())

        // 전면 광고 미리 로드 (strings.xml의 interstitial_ad_unit_id)
        loadInterstitial()
    }

    /**
     * file:// 로컬 화면만 WebView 안에서 열고, 나머지(http/https 등)는 외부 브라우저로 위임합니다.
     * true를 돌려주면 WebView가 그 주소를 직접 열지 않습니다.
     */
    private fun handleUrl(uri: Uri): Boolean {
        if (uri.scheme == "file" || uri.host == "localhost") return false
        openExternally(uri)
        // 외부 브라우저를 열지 못하더라도 WebView 안에서 외부 사이트를 열지 않도록 항상 true
        return true
    }

    private fun openExternally(uri: Uri): Boolean = try {
        // Intent.ACTION_VIEW → 휴대폰 기본 브라우저(크롬 등)로 열림
        val intent = Intent(Intent.ACTION_VIEW, uri)
        startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "외부 브라우저를 열 수 없습니다: $uri", e)
        false
    }

    /* ===== AdMob 전면 광고 ===== */

    private fun loadInterstitial() {
        InterstitialAd.load(
            this,
            getString(R.string.interstitial_ad_unit_id),
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    Log.w(TAG, "전면 광고 로드 실패: ${error.message}")
                }
            }
        )
    }

    /**
     * 「환급액 계산하기」 버튼을 누른 직후 호출됩니다.
     * - 최소 90초 간격(쿨다운)
     * - 앱을 새로 켠 세션(실행)당 최대 2회
     * 조건을 벗어나면 광고를 띄우지 않습니다.
     */
    private fun maybeShowInterstitial() {
        val ad = interstitialAd ?: return
        if (interstitialShownCount >= MAX_INTERSTITIALS_PER_SESSION) return
        val now = SystemClock.elapsedRealtime()
        if (lastInterstitialShownAt != 0L && now - lastInterstitialShownAt < INTERSTITIAL_COOLDOWN_MS) return

        interstitialAd = null
        interstitialShownCount++
        lastInterstitialShownAt = now

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                loadInterstitial()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loadInterstitial()
            }
        }
        ad.show(this)
    }

    inner class WebAppInterface {
        @JavascriptInterface
        fun requestInterstitial() {
            runOnUiThread { maybeShowInterstitial() }
        }
    }

    // 뒤로가기: 웹페이지 히스토리가 있으면 뒤로, 없으면 앱 종료
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adView.isInitialized) adView.resume()
    }

    override fun onPause() {
        if (::adView.isInitialized) adView.pause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::adView.isInitialized) adView.destroy()
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "YearendCalc"
        private const val INTERSTITIAL_COOLDOWN_MS = 90_000L   // 최소 90초 간격
        private const val MAX_INTERSTITIALS_PER_SESSION = 2   // 앱 실행(세션)당 최대 2회
    }
}
