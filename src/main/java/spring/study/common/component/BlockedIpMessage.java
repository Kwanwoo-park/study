package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class BlockedIpMessage {
    private static final Map<String, String> TRANSLATIONS = Map.ofEntries(
            Map.entry("ko", "해킹이 의심되어 차단합니다"),
            Map.entry("en", "Access blocked due to suspected hacking."),
            Map.entry("ja", "ハッキングの疑いがあるため、アクセスをブロックします。"),
            Map.entry("zh-Hans", "因疑似黑客攻击，已阻止访问。"),
            Map.entry("zh-Hant", "因疑似駭客攻擊，已封鎖存取。"),
            Map.entry("es", "Se ha bloqueado el acceso por sospecha de un ataque informático."),
            Map.entry("fr", "L’accès a été bloqué en raison d’une tentative de piratage suspectée."),
            Map.entry("de", "Der Zugriff wurde wegen eines vermuteten Hackerangriffs gesperrt."),
            Map.entry("pt", "O acesso foi bloqueado devido à suspeita de uma tentativa de ataque informático."),
            Map.entry("it", "L’accesso è stato bloccato per un sospetto attacco informatico."),
            Map.entry("nl", "De toegang is geblokkeerd vanwege een vermoedelijke hackpoging."),
            Map.entry("pl", "Dostęp został zablokowany z powodu podejrzenia ataku hakerskiego."),
            Map.entry("ru", "Доступ заблокирован из-за подозрения на хакерскую атаку."),
            Map.entry("uk", "Доступ заблоковано через підозру на хакерську атаку."),
            Map.entry("tr", "Şüpheli bir siber saldırı nedeniyle erişim engellendi."),
            Map.entry("ar", "تم حظر الوصول بسبب الاشتباه في محاولة اختراق."),
            Map.entry("fa", "دسترسی به دلیل احتمال تلاش برای نفوذ مسدود شده است."),
            Map.entry("he", "הגישה נחסמה עקב חשד לניסיון פריצה."),
            Map.entry("hi", "हैकिंग की आशंका के कारण पहुँच रोक दी गई है।"),
            Map.entry("bn", "হ্যাকিংয়ের সন্দেহে প্রবেশ বন্ধ করা হয়েছে।"),
            Map.entry("id", "Akses diblokir karena diduga ada upaya peretasan."),
            Map.entry("ms", "Akses disekat kerana disyaki berlaku percubaan penggodaman."),
            Map.entry("vi", "Quyền truy cập đã bị chặn do nghi ngờ có hành vi tấn công mạng."),
            Map.entry("th", "การเข้าถึงถูกปิดกั้นเนื่องจากสงสัยว่ามีการพยายามเจาะระบบ")
    );
    private static final Map<String, String> COUNTRY_CODES_BY_NAME = countryCodesByName();

    private final IpLocationService locations;

    public Text resolve(String address, HttpServletRequest request) {
        IpLocationResponse location = locations.findForBlockedClient(address);
        String countryCode = location.countryCode();
        if (countryCode == null && location.country() != null) {
            countryCode = COUNTRY_CODES_BY_NAME.get(location.country());
        }

        String language = countryLanguage(countryCode);
        if (language == null) language = browserLanguage(request);
        return new Text(language, TRANSLATIONS.get(language));
    }

    private String countryLanguage(String countryCode) {
        return switch (countryCode == null ? "" : countryCode) {
            case "KR", "KP" -> "ko";
            case "JP" -> "ja";
            case "CN" -> "zh-Hans";
            case "TW", "HK", "MO" -> "zh-Hant";
            case "US", "GB", "AU", "NZ", "IE" -> "en";
            case "ES", "MX", "AR", "BO", "CL", "CO", "CR", "CU", "DO", "EC", "GT", "HN", "NI", "PA", "PE", "PR", "PY", "SV", "UY", "VE" -> "es";
            case "FR", "MC", "SN", "CI" -> "fr";
            case "DE", "AT", "LI" -> "de";
            case "PT", "BR", "AO", "MZ" -> "pt";
            case "IT", "SM" -> "it";
            case "NL" -> "nl";
            case "PL" -> "pl";
            case "RU", "BY" -> "ru";
            case "UA" -> "uk";
            case "TR" -> "tr";
            case "AE", "BH", "DZ", "EG", "IQ", "JO", "KW", "LB", "LY", "MA", "OM", "PS", "QA", "SA", "SD", "SY", "TN", "YE" -> "ar";
            case "IR" -> "fa";
            case "IL" -> "he";
            case "IN" -> "hi";
            case "BD" -> "bn";
            case "ID" -> "id";
            case "MY", "BN" -> "ms";
            case "VN" -> "vi";
            case "TH" -> "th";
            default -> null;
        };
    }

    private String browserLanguage(HttpServletRequest request) {
        if (request.getHeader(HttpHeaders.ACCEPT_LANGUAGE) != null) {
            Enumeration<Locale> locales = request.getLocales();
            while (locales.hasMoreElements()) {
                Locale locale = locales.nextElement();
                String language = locale.getLanguage();
                if ("zh".equals(language)) {
                    language = "Hant".equals(locale.getScript()) || "zh-Hant".equals(countryLanguage(locale.getCountry()))
                            ? "zh-Hant" : "zh-Hans";
                }
                if (TRANSLATIONS.containsKey(language)) return language;
            }
        }
        return "en";
    }

    private static Map<String, String> countryCodesByName() {
        Map<String, String> codes = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            Locale country = new Locale.Builder().setRegion(code).build();
            codes.put(country.getDisplayCountry(Locale.KOREAN), code);
            codes.put(country.getDisplayCountry(Locale.ENGLISH), code);
        }
        return Map.copyOf(codes);
    }

    public record Text(String language, String message) {
    }
}
