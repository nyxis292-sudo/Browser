package com.browser.app;

import android.net.Uri;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Chặn quảng cáo: theo tên miền (kể cả subdomain) + một vài mẫu URL + ẩn phần tử quảng cáo. */
final class AdBlock {
    private AdBlock() {}

    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            // Google
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
            "2mdn.net", "admob.com", "googletagservices.com", "pagead2.googlesyndication.com",
            // Mạng quảng cáo lớn
            "adnxs.com", "adsrvr.org", "criteo.com", "criteo.net", "rubiconproject.com", "pubmatic.com",
            "openx.net", "casalemedia.com", "advertising.com", "adform.net", "amazon-adsystem.com",
            "moatads.com", "scorecardresearch.com", "quantserve.com", "smartadserver.com", "teads.tv",
            "bidswitch.net", "ads.yahoo.com", "yieldmo.com", "sharethrough.com", "33across.com",
            "lijit.com", "sovrn.com", "contextweb.com", "adsafeprotected.com", "serving-sys.com",
            "taboola.com", "outbrain.com", "mgid.com", "revcontent.com", "adskeeper.com", "zedo.com",
            "media.net", "adcolony.com", "applovin.com", "unityads.unity3d.com", "inmobi.com",
            "mopub.com", "smaato.net", "vungle.com", "chartboost.com", "ironsrc.com",
            // Popup / popunder / redirect
            "popads.net", "popcash.net", "propellerads.com", "exoclick.com", "exosrv.com", "juicyads.com",
            "trafficjunky.com", "trafficfactory.biz", "adsterra.com", "hilltopads.net", "clickadu.com",
            "onclickads.net", "onclkds.com", "a-ads.com", "bidvertiser.com", "revenuehits.com",
            "popunder.net", "realsrv.com", "tsyndicate.com", "magsrv.com", "pemsrv.com", "adsco.re",
            "acscdn.com", "ad-delivery.net", "yllix.com", "adcash.com", "richpush.co", "pushame.com",
            "monetag.com", "profitableratecpm.com", "highperformanceformat.com", "effectivegatecpm.com",
            // Việt Nam
            "adtima.vn", "admicro.vn", "eclick.vn", "ambientplatform.vn", "adnetwork.vn", "vcmedia.vn",
            "adsplay.net", "bidtheatre.com"
    ));

    private static final String[] PATTERNS = {
            "/pagead/", "adsbygoogle", "googleads.g.", "/adserver/", "/ad-server/", "/doubleclick/"
    };

    static boolean blocked(Uri u) {
        String h = u.getHost();
        if (h == null) return false;
        h = h.toLowerCase();
        while (true) {
            if (HOSTS.contains(h)) return true;
            int i = h.indexOf('.');
            if (i < 0) break;
            h = h.substring(i + 1);
        }
        return false;
    }

    static boolean blockedResource(Uri u) {
        if (blocked(u)) return true;
        String s = u.toString().toLowerCase();
        for (String p : PATTERNS) {
            if (s.contains(p)) return true;
        }
        return false;
    }

    private static final String HIDE =
            "ins.adsbygoogle,.adsbygoogle,"
            + "iframe[src*=\"doubleclick.net\"],iframe[src*=\"googlesyndication.com\"],iframe[src*=\"adnxs.com\"],"
            + "div[id^=\"div-gpt-ad\"],div[id^=\"google_ads\"],iframe[id^=\"google_ads\"],"
            + "a[href*=\"doubleclick.net\"],[id^=\"taboola-\"],.taboola,.OUTBRAIN,"
            + "[data-ad-slot],[data-google-query-id]";

    static final String COSMETIC_JS =
            "(function(){try{if(document.getElementById('__ab'))return;"
            + "var s=document.createElement('style');s.id='__ab';"
            + "s.textContent='" + HIDE + "{display:none!important}';"
            + "(document.head||document.documentElement).appendChild(s);}catch(e){}})();";
}
