using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HaiMedia.Seerr;

/// <summary>Result of a proxied Seerr call: status code + JSON body.</summary>
public sealed record SeerrResponse(int Status, string Body);

/// <summary>Server-side Seerr client: keeps the API key on the server and acts as the mapped Seerr user.</summary>
public class SeerrClient
{
    public const string HttpClientName = "HaiMedia.Seerr";
    private static readonly TimeSpan MapTtl = TimeSpan.FromMinutes(10);
    private static readonly TimeSpan MissRetry = TimeSpan.FromSeconds(30);

    private readonly IHttpClientFactory _httpFactory;
    private readonly ILogger<SeerrClient> _logger;
    private readonly SemaphoreSlim _mapLock = new(1, 1);
    private Dictionary<string, int> _map = new();
    private DateTime _mapLoaded = DateTime.MinValue;
    private string _mapSource = string.Empty;

    public SeerrClient(IHttpClientFactory httpFactory, ILogger<SeerrClient> logger)
    {
        _httpFactory = httpFactory;
        _logger = logger;
    }

    public static bool IsConfigured(Configuration.PluginConfiguration c)
        => !string.IsNullOrWhiteSpace(c.SeerrUrl) && !string.IsNullOrWhiteSpace(c.SeerrApiKey)
           && Uri.TryCreate(c.SeerrUrl.Trim(), UriKind.Absolute, out var u) && (u.Scheme == Uri.UriSchemeHttp || u.Scheme == Uri.UriSchemeHttps);

    public static string ApiBase(string url)
    {
        var b = url.Trim().TrimEnd('/');
        if (b.EndsWith("/api/v1", StringComparison.OrdinalIgnoreCase))
        {
            b = b[..^7];
        }

        return b + "/api/v1/";
    }

    private static string Error(string message) => JsonSerializer.Serialize(new { message });

    /// <summary>Proxies an allow-listed call for a Jellyfin user.</summary>
    public async Task<SeerrResponse> ForwardAsync(string method, string path, string query, string? body, string jellyfinUserId, CancellationToken ct)
    {
        var cfg = Plugin.Instance?.Configuration;
        if (cfg is null || !IsConfigured(cfg))
        {
            return new SeerrResponse(503, Error("Jellyseerr is not configured in the Hai Media plugin settings."));
        }

        int? seerrUser;
        try
        {
            seerrUser = await FindUserAsync(cfg, jellyfinUserId, ct).ConfigureAwait(false);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or JsonException)
        {
            _logger.LogWarning(e, "Hai Media: could not read the Seerr user list");
            return new SeerrResponse(502, Error("Jellyseerr is unreachable."));
        }

        if (seerrUser is null)
        {
            return new SeerrResponse(403, Error("No Jellyseerr account is linked to this Jellyfin user. Sign in to Jellyseerr once with your Jellyfin account, or ask the server owner to import you."));
        }

        using var req = new HttpRequestMessage(new HttpMethod(method.ToUpperInvariant()), ApiBase(cfg.SeerrUrl) + path + query);
        req.Headers.Add("X-Api-Key", cfg.SeerrApiKey.Trim());
        req.Headers.Add("X-Api-User", seerrUser.Value.ToString(System.Globalization.CultureInfo.InvariantCulture));
        req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        if (body is not null)
        {
            req.Content = new StringContent(body, Encoding.UTF8, "application/json");
        }

        try
        {
            using var res = await _httpFactory.CreateClient(HttpClientName).SendAsync(req, ct).ConfigureAwait(false);
            var text = await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
            if (string.IsNullOrEmpty(text))
            {
                text = res.IsSuccessStatusCode ? "{}" : Error(res.ReasonPhrase ?? "Error");
            }

            return new SeerrResponse((int)res.StatusCode, text);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
        {
            _logger.LogWarning(e, "Hai Media: Seerr call failed ({Method} {Path})", method, path);
            return new SeerrResponse(502, Error("Jellyseerr is unreachable."));
        }
    }

    private async Task<int?> FindUserAsync(Configuration.PluginConfiguration cfg, string jellyfinUserId, CancellationToken ct)
    {
        var source = ApiBase(cfg.SeerrUrl) + "|" + cfg.SeerrApiKey.GetHashCode(StringComparison.Ordinal);
        var age = DateTime.UtcNow - _mapLoaded;
        var hit = source == _mapSource ? SeerrUserMap.Find(_map, jellyfinUserId) : null;
        if (hit is not null && age < MapTtl)
        {
            return hit;
        }

        // Unknown user: reload, but not more often than every 30 s (a new Seerr user may just have been imported).
        if (hit is null && source == _mapSource && age < MissRetry)
        {
            return null;
        }

        await _mapLock.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            if (!(source == _mapSource && DateTime.UtcNow - _mapLoaded < MissRetry))
            {
                _map = await LoadMapAsync(cfg, ct).ConfigureAwait(false);
                _mapLoaded = DateTime.UtcNow;
                _mapSource = source;
            }

            return SeerrUserMap.Find(_map, jellyfinUserId);
        }
        finally
        {
            _mapLock.Release();
        }
    }

    private async Task<Dictionary<string, int>> LoadMapAsync(Configuration.PluginConfiguration cfg, CancellationToken ct)
    {
        var map = new Dictionary<string, int>();
        var client = _httpFactory.CreateClient(HttpClientName);
        const int take = 100;
        for (var skip = 0; skip < 5000; skip += take)
        {
            using var req = new HttpRequestMessage(HttpMethod.Get, $"{ApiBase(cfg.SeerrUrl)}user?take={take}&skip={skip}");
            req.Headers.Add("X-Api-Key", cfg.SeerrApiKey.Trim());
            using var res = await client.SendAsync(req, ct).ConfigureAwait(false);
            if (res.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
            {
                throw new HttpRequestException("Seerr rejected the API key", null, res.StatusCode);
            }

            res.EnsureSuccessStatusCode();
            await using var s = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            using var doc = await JsonDocument.ParseAsync(s, cancellationToken: ct).ConfigureAwait(false);
            if (SeerrUserMap.AddPage(doc.RootElement, map) < take)
            {
                break;
            }
        }

        return map;
    }

    /// <summary>Admin "test connection": checks URL + key and returns how many Seerr users are linked to Jellyfin.</summary>
    public async Task<(bool Ok, string Message)> TestAsync(Configuration.PluginConfiguration cfg, CancellationToken ct)
    {
        if (!IsConfigured(cfg))
        {
            return (false, "URL or API key missing");
        }

        try
        {
            var map = await LoadMapAsync(cfg, ct).ConfigureAwait(false);
            return (true, map.Count.ToString(System.Globalization.CultureInfo.InvariantCulture));
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or JsonException)
        {
            return (false, e.Message);
        }
    }
}
