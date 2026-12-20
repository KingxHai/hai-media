using System.Net.Http.Headers;
using System.Text;
using System.Text.Json.Nodes;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HaiMedia.Arr;

/// <summary>Result of an admin action in Sonarr.</summary>
public sealed record ArrResult(bool Ok, string Message, string? Series = null);

/// <summary>
/// Pure Sonarr logic (no HTTP), tested in ArrTests: stop following one season of a series in Sonarr's own JSON.
/// </summary>
public static class SonarrLogic
{
    /// <summary>Sets seasons[n].monitored = false in a Sonarr series object. False when the season isn't there.</summary>
    public static bool UnmonitorSeason(JsonObject series, int season)
    {
        if (series["seasons"] is not JsonArray seasons)
        {
            return false;
        }

        var found = false;
        foreach (var s in seasons.OfType<JsonObject>())
        {
            if (s["seasonNumber"]?.GetValue<int>() == season)
            {
                s["monitored"] = false;
                found = true;
            }
        }

        return found;
    }

    /// <summary>Episode ids of [season] in Sonarr's /api/v3/episode answer.</summary>
    public static List<int> EpisodeIds(JsonArray episodes, int season) =>
        episodes.OfType<JsonObject>()
            .Where(e => e["seasonNumber"]?.GetValue<int>() == season && e["id"] is not null)
            .Select(e => e["id"]!.GetValue<int>())
            .ToList();

    /// <summary>"http://host:8989/" → "http://host:8989"; null when it isn't an http(s) URL.</summary>
    public static string? BaseUrl(string? url)
    {
        if (string.IsNullOrWhiteSpace(url) || !Uri.TryCreate(url.Trim(), UriKind.Absolute, out var u) || (u.Scheme != "http" && u.Scheme != "https"))
        {
            return null;
        }

        return u.GetLeftPart(UriPartial.Path).TrimEnd('/');
    }
}

/// <summary>Talks to Sonarr with the admin's API key from the plugin settings (server side only).</summary>
public class SonarrClient
{
    private readonly IHttpClientFactory _httpFactory;
    private readonly ILogger<SonarrClient> _logger;

    public SonarrClient(IHttpClientFactory httpFactory, ILogger<SonarrClient> logger)
    {
        _httpFactory = httpFactory;
        _logger = logger;
    }

    public static bool IsConfigured(Configuration.PluginConfiguration c) => SonarrLogic.BaseUrl(c.SonarrUrl) is not null && !string.IsNullOrWhiteSpace(c.SonarrApiKey);

    private async Task<(int Status, string Body)> SendAsync(string baseUrl, string key, HttpMethod method, string path, string? json, CancellationToken ct)
    {
        using var req = new HttpRequestMessage(method, baseUrl + path);
        req.Headers.Add("X-Api-Key", key);
        req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        if (json is not null)
        {
            req.Content = new StringContent(json, Encoding.UTF8, "application/json");
        }

        using var res = await _httpFactory.CreateClient(Seerr.SeerrClient.HttpClientName).SendAsync(req, ct).ConfigureAwait(false);
        return ((int)res.StatusCode, await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false));
    }

    /// <summary>Settings page "Test": reaches Sonarr with this URL + key.</summary>
    public async Task<ArrResult> TestAsync(string? url, string? key, CancellationToken ct)
    {
        var baseUrl = SonarrLogic.BaseUrl(url);
        if (baseUrl is null || string.IsNullOrWhiteSpace(key))
        {
            return new ArrResult(false, "URL or API key missing");
        }

        try
        {
            var (status, body) = await SendAsync(baseUrl, key.Trim(), HttpMethod.Get, "/api/v3/system/status", null, ct).ConfigureAwait(false);
            if (status is < 200 or > 299)
            {
                return new ArrResult(false, "HTTP " + status);
            }

            var version = JsonNode.Parse(body)?["version"]?.GetValue<string>() ?? "?";
            return new ArrResult(true, version);
        }
        catch (Exception ex)
        {
            return new ArrResult(false, ex.Message);
        }
    }

    /// <summary>
    /// Stop following one season: the season and its episodes are set to unmonitored, so Sonarr doesn't download it
    /// again once Jellyfin deleted the files.
    /// </summary>
    public async Task<ArrResult> UnmonitorSeasonAsync(int tvdbId, int season, CancellationToken ct)
    {
        var c = Plugin.Instance!.Configuration;
        var baseUrl = SonarrLogic.BaseUrl(c.SonarrUrl);
        if (baseUrl is null || string.IsNullOrWhiteSpace(c.SonarrApiKey))
        {
            return new ArrResult(false, "Sonarr is not set up in the Hai Media plugin");
        }

        var key = c.SonarrApiKey.Trim();
        try
        {
            var (s1, b1) = await SendAsync(baseUrl, key, HttpMethod.Get, "/api/v3/series?tvdbId=" + tvdbId, null, ct).ConfigureAwait(false);
            if (s1 is < 200 or > 299)
            {
                return new ArrResult(false, "Sonarr: HTTP " + s1);
            }

            if (JsonNode.Parse(b1) is not JsonArray list || list.Count == 0 || list[0] is not JsonObject series)
            {
                return new ArrResult(false, "Not in Sonarr");
            }

            var id = series["id"]!.GetValue<int>();
            var title = series["title"]?.GetValue<string>();
            if (!SonarrLogic.UnmonitorSeason(series, season))
            {
                return new ArrResult(false, "Season not in Sonarr", title);
            }

            var (s2, _) = await SendAsync(baseUrl, key, HttpMethod.Put, "/api/v3/series/" + id, series.ToJsonString(), ct).ConfigureAwait(false);
            if (s2 is < 200 or > 299)
            {
                return new ArrResult(false, "Sonarr: HTTP " + s2, title);
            }

            // The episodes too (a monitored episode in an unmonitored season can still be searched for)
            var (s3, b3) = await SendAsync(baseUrl, key, HttpMethod.Get, "/api/v3/episode?seriesId=" + id + "&seasonNumber=" + season, null, ct).ConfigureAwait(false);
            if (s3 is >= 200 and <= 299 && JsonNode.Parse(b3) is JsonArray eps)
            {
                var ids = SonarrLogic.EpisodeIds(eps, season);
                if (ids.Count > 0)
                {
                    var payload = new JsonObject { ["episodeIds"] = new JsonArray(ids.Select(x => (JsonNode)x).ToArray()), ["monitored"] = false };
                    await SendAsync(baseUrl, key, HttpMethod.Put, "/api/v3/episode/monitor", payload.ToJsonString(), ct).ConfigureAwait(false);
                }
            }

            _logger.LogInformation("Hai Media: Sonarr no longer follows {Series} season {Season}", title, season);
            return new ArrResult(true, "ok", title);
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Hai Media: Sonarr season unmonitor failed");
            return new ArrResult(false, ex.Message);
        }
    }
}
