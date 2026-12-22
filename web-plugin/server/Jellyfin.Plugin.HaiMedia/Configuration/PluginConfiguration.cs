using MediaBrowser.Model.Plugins;

namespace Jellyfin.Plugin.HaiMedia.Configuration;

/// <summary>Admin settings (Dashboard → Plugins → Hai Media).</summary>
public class PluginConfiguration : BasePluginConfiguration
{
    /// <summary>Base URL of Jellyseerr/Overseerr, e.g. https://requests.example.com (no /api/v1).</summary>
    public string SeerrUrl { get; set; } = string.Empty;

    /// <summary>Seerr API key (Settings → General). Never sent to browsers.</summary>
    public string SeerrApiKey { get; set; } = string.Empty;

    /// <summary>Base URL of Sonarr, e.g. http://192.168.1.10:8989 (no /api/v3). Optional: lets admins stop following a season.</summary>
    public string SonarrUrl { get; set; } = string.Empty;

    /// <summary>Sonarr API key (Settings → General → Security). Never sent to browsers or apps.</summary>
    public string SonarrApiKey { get; set; } = string.Empty;

    public bool EnableRequests { get; set; } = true;

    public bool EnableHome { get; set; } = true;

    public bool EnableLogbook { get; set; } = true;

    public bool EnableSeriesTracks { get; set; } = true;

    /// <summary>Featured carousel at the top of the home page (hm-hero.js).</summary>
    public bool EnableHero { get; set; } = true;

    /// <summary>Muted YouTube trailer behind the featured carousel (desktop/tablet only).</summary>
    public bool EnableHeroTrailers { get; set; } = true;

    /// <summary>"Done, may be deleted" button on movie/series pages + the admin list (hm-done.js).</summary>
    public bool EnableDone { get; set; } = true;

    /// <summary>
    /// Start films and episodes in their original language for everyone without a fixed audio language. Off by default:
    /// it changes what other apps on this server play as well.
    /// </summary>
    public bool EnableOriginalAudio { get; set; }

    /// <summary>Developer demo page + home row from hm-demo.js.</summary>
    public bool EnableDemo { get; set; }
}
