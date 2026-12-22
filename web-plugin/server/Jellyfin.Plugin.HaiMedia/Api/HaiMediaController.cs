using System.Net.Mime;
using System.Text;
using System.Text.Json;
using Jellyfin.Plugin.HaiMedia.Injection;
using Jellyfin.Plugin.HaiMedia.Seerr;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HaiMedia.Api;

/// <summary>Hai Media endpoints: config, Seerr proxy, embedded web files.</summary>
[ApiController]
[Route("HaiMedia")]
public class HaiMediaController : ControllerBase
{
    private const int MaxBody = 64 * 1024;
    private static readonly JsonSerializerOptions Camel = new(JsonSerializerDefaults.Web);
    private readonly SeerrClient _seerr;
    private readonly Arr.SonarrClient _sonarr;
    private readonly Done.DoneStore _done;
    private readonly MediaBrowser.Controller.Library.ILibraryManager _library;
    private readonly MediaBrowser.Controller.Library.IUserManager _users;

    public HaiMediaController(SeerrClient seerr, Arr.SonarrClient sonarr, Done.DoneStore done,
        MediaBrowser.Controller.Library.ILibraryManager library, MediaBrowser.Controller.Library.IUserManager users)
    {
        _seerr = seerr;
        _sonarr = sonarr;
        _done = done;
        _library = library;
        _users = users;
    }

    private static Configuration.PluginConfiguration Cfg => Plugin.Instance!.Configuration;

    private string? UserId => User.Claims.FirstOrDefault(c => c.Type == "Jellyfin-UserId")?.Value;

    private ContentResult Json(int status, object value) => new()
    {
        StatusCode = status,
        ContentType = MediaTypeNames.Application.Json,
        Content = JsonSerializer.Serialize(value, Camel),
    };

    /// <summary>Public client config for signed-in users (no secrets).</summary>
    [HttpGet("Config")]
    [Authorize]
    public ActionResult GetConfig()
    {
        var c = Cfg;
        var features = new Dictionary<string, bool>
        {
            ["requests"] = c.EnableRequests,
            ["home"] = c.EnableHome,
            ["logbook"] = c.EnableLogbook,
            ["hero"] = c.EnableHero,
            ["seriesTracks"] = c.EnableSeriesTracks,
            ["done"] = c.EnableDone,
            ["demo"] = c.EnableDemo,
        };
        var modules = WebAssets.ModuleIds()
            .Where(id => !features.TryGetValue(FeatureKey(id), out var on) || on)
            .Select(id => new
            {
                id,
                js = $"hm-{id}.js",
                css = WebAssets.Exists($"hm-{id}.css") ? $"hm-{id}.css" : null,
            });
        return Json(200, new
        {
            version = WebAssets.Version,
            seerrEnabled = c.EnableRequests && SeerrClient.IsConfigured(c),
            features = new
            {
                requests = c.EnableRequests,
                home = c.EnableHome,
                logbook = c.EnableLogbook,
                hero = c.EnableHero,
                heroTrailers = c.EnableHero && c.EnableHeroTrailers,
                seriesTracks = c.EnableSeriesTracks,
                done = c.EnableDone,
                originalAudio = c.EnableOriginalAudio,
            },
            modules,
        });
    }

    /// <summary>Module id (from hm-&lt;id&gt;.js, kebab-case) → feature flag name: "series-tracks" → "seriesTracks".</summary>
    internal static string FeatureKey(string id)
    {
        var parts = id.Split('-', StringSplitOptions.RemoveEmptyEntries);
        return string.Concat(parts.Select((p, i) => i == 0 ? p : char.ToUpperInvariant(p[0]) + p[1..]));
    }

    /// <summary>Allow-listed proxy to Jellyseerr/Overseerr, acting as the caller's Seerr user.</summary>
    [HttpGet("Seerr/{**path}")]
    [HttpPost("Seerr/{**path}")]
    [HttpDelete("Seerr/{**path}")]
    [Authorize]
    public async Task<ActionResult> Seerr(string path, CancellationToken ct)
    {
        var uid = UserId;
        if (string.IsNullOrEmpty(uid))
        {
            return Json(403, new { message = "A Jellyfin user session is required." });
        }

        if (!Cfg.EnableRequests)
        {
            return Json(404, new { message = "Requests are turned off in the Hai Media plugin." });
        }

        var method = Request.Method;
        var allowed = SeerrPathPolicy.Check(method, path);
        if (allowed is null)
        {
            return Json(403, new { message = $"Path not allowed: {method} {path}" });
        }

        // Approve/decline/retry: Jellyfin admins only (Jellyseerr checks the linked Seerr user's rights as well)
        if (SeerrPathPolicy.IsAdminOnly(method, allowed) && !User.IsInRole("Administrator"))
        {
            return Json(403, new { message = "Only administrators can manage requests." });
        }

        string? body = null;
        if (HttpMethods.IsPost(method))
        {
            if (Request.ContentLength > MaxBody)
            {
                return Json(413, new { message = "Body too large." });
            }

            using var reader = new StreamReader(Request.Body, Encoding.UTF8);
            var buf = new char[MaxBody + 1];
            var n = await reader.ReadBlockAsync(buf, ct).ConfigureAwait(false);
            if (n > MaxBody)
            {
                return Json(413, new { message = "Body too large." });
            }

            body = new string(buf, 0, n);
        }

        var res = await _seerr.ForwardAsync(method, allowed, Request.QueryString.Value ?? string.Empty, body, uid, ct).ConfigureAwait(false);
        return new ContentResult { StatusCode = res.Status, ContentType = MediaTypeNames.Application.Json, Content = res.Body };
    }

    /// <summary>Embedded browser files (hm-core.js, modules, CSS). Anonymous: index.html loads them before sign-in.</summary>
    [HttpGet("web/{file}")]
    [AllowAnonymous]
    public ActionResult GetWebFile(string file)
    {
        // List of every browser file, for apps that bundle the client (Apps2Samsung fork: Samsung TVs)
        if (file == "files.json")
        {
            Response.Headers.CacheControl = "no-cache";
            return Json(200, new { version = WebAssets.Version, files = WebAssets.Files });
        }

        var s = WebAssets.Open(file);
        if (s is null)
        {
            return NotFound();
        }

        // URLs carry ?v=<content hash>, so a long cache is safe; without it keep it short.
        Response.Headers.CacheControl = Request.Query.ContainsKey("v") ? "public, max-age=604800, immutable" : "no-cache";
        return File(s, WebAssets.ContentType(file));
    }

    /// <summary>Admin status for the settings page: is File Transformation present, is the injection registered.</summary>
    [HttpGet("Status")]
    [Authorize(Policy = "RequiresElevation")]
    public ActionResult GetStatus()
        => Json(200, new
        {
            version = WebAssets.Version,
            fileTransformation = InjectionService.FileTransformationFound,
            injected = InjectionService.Registered,
            requestTimeInjection = Injection.IndexInjectionMiddleware.Active,
            files = WebAssets.Files,
        });

    /// <summary>Admin: test Seerr URL + key (unsaved values from the form; empty key = the saved key).</summary>
    [HttpPost("SeerrTest")]
    [Authorize(Policy = "RequiresElevation")]
    public async Task<ActionResult> TestSeerr([FromBody] SeerrTestRequest req, CancellationToken ct)
    {
        var c = new Configuration.PluginConfiguration
        {
            SeerrUrl = string.IsNullOrWhiteSpace(req.Url) ? Cfg.SeerrUrl : req.Url,
            SeerrApiKey = string.IsNullOrWhiteSpace(req.ApiKey) ? Cfg.SeerrApiKey : req.ApiKey,
        };
        var (ok, message) = await _seerr.TestAsync(c, ct).ConfigureAwait(false);
        return Json(200, new { ok, message });
    }

    /// <summary>Admin: which *arr actions are available (the app shows the Sonarr part of a season delete only then).</summary>
    [HttpGet("Arr/Status")]
    [Authorize(Policy = "RequiresElevation")]
    public ActionResult ArrStatus() => Json(200, new { sonarr = Arr.SonarrClient.IsConfigured(Cfg) });

    /// <summary>Admin: stop following one season in Sonarr (after the app deleted its files through Jellyfin).</summary>
    [HttpPost("Arr/Sonarr/UnmonitorSeason")]
    [Authorize(Policy = "RequiresElevation")]
    public async Task<ActionResult> UnmonitorSeason([FromBody] SeasonRequest req, CancellationToken ct)
    {
        if (req.TvdbId <= 0 || req.Season < 0)
        {
            return Json(400, new { ok = false, message = "tvdbId and season are required" });
        }

        var r = await _sonarr.UnmonitorSeasonAsync(req.TvdbId, req.Season, ct).ConfigureAwait(false);
        return Json(r.Ok ? 200 : 502, new { ok = r.Ok, message = r.Message, series = r.Series });
    }

    /// <summary>Admin: test Sonarr URL + key (unsaved values from the form; empty key = the saved key).</summary>
    [HttpPost("SonarrTest")]
    [Authorize(Policy = "RequiresElevation")]
    public async Task<ActionResult> TestSonarr([FromBody] SeerrTestRequest req, CancellationToken ct)
    {
        var r = await _sonarr.TestAsync(string.IsNullOrWhiteSpace(req.Url) ? Cfg.SonarrUrl : req.Url,
            string.IsNullOrWhiteSpace(req.ApiKey) ? Cfg.SonarrApiKey : req.ApiKey, ct).ConfigureAwait(false);
        return Json(200, new { ok = r.Ok, message = r.Message });
    }

    // ---------- "Done / may be deleted" marks ----------

    /// <summary>A movie or series in the library (other types can't be marked).</summary>
    private MediaBrowser.Controller.Entities.BaseItem? Title(string id)
    {
        if (!Guid.TryParse(id, out var g)) return null;
        var item = _library.GetItemById(g);
        return item is MediaBrowser.Controller.Entities.Movies.Movie or MediaBrowser.Controller.Entities.TV.Series ? item : null;
    }

    /// <summary>The caller's own marks (item ids, 32 hex).</summary>
    [HttpGet("Done/Mine")]
    [Authorize]
    public ActionResult DoneMine()
    {
        var uid = Done.DoneLogic.NormaliseId(UserId);
        if (uid is null || !Cfg.EnableDone) return Json(uid is null ? 403 : 404, new { items = Array.Empty<string>() });
        return Json(200, new { items = Done.DoneLogic.ForUser(_done.All(), uid) });
    }

    /// <summary>Mark (or unmark) a movie or series as "done, may be deleted" for the caller.</summary>
    [HttpPost("Done/{itemId}")]
    [Authorize]
    public ActionResult DoneSet(string itemId, [FromBody] DoneRequest req)
    {
        var uid = Done.DoneLogic.NormaliseId(UserId);
        if (uid is null) return Json(403, new { message = "A Jellyfin user session is required." });
        if (!Cfg.EnableDone) return Json(404, new { message = "Turned off in the Hai Media plugin." });
        var id = Done.DoneLogic.NormaliseId(itemId);
        if (id is null || Title(id) is null) return Json(404, new { message = "Only movies and series can be marked." });
        var name = _users.GetUserById(Guid.Parse(uid))?.Username ?? "?";
        _done.Update(m => Done.DoneLogic.Set(m, id, uid, name, req.Done, DateTimeOffset.UtcNow));
        return Json(200, new { done = req.Done });
    }

    /// <summary>Admin: every marked title with who marked it and when (titles that are gone are dropped).</summary>
    [HttpGet("Done")]
    [Authorize(Policy = "RequiresElevation")]
    public ActionResult DoneList()
    {
        _done.Update(m => Done.DoneLogic.Prune(m, id => Title(id) is not null));
        var items = Done.DoneLogic.Group(_done.All()).Select(g =>
        {
            var t = Title(g.ItemId)!;
            return new
            {
                itemId = g.ItemId,
                name = t.Name,
                year = t.ProductionYear,
                type = t is MediaBrowser.Controller.Entities.TV.Series ? "Series" : "Movie",
                marks = g.Marks.Select(m => new { userId = m.UserId, userName = m.UserName, markedAt = m.MarkedAt }),
            };
        });
        return Json(200, new { users = _users.GetUsersIds().Count(), items });
    }

    /// <summary>Admin: clear all marks of a title ("keep it", or after deleting it).</summary>
    [HttpDelete("Done/{itemId}")]
    [Authorize(Policy = "RequiresElevation")]
    public ActionResult DoneClear(string itemId)
    {
        var id = Done.DoneLogic.NormaliseId(itemId);
        if (id is null) return Json(400, new { message = "Bad item id." });
        _done.Update(m => Done.DoneLogic.Clear(m, id));
        return Json(200, new { cleared = true });
    }

    public sealed class DoneRequest
    {
        public bool Done { get; set; } = true;
    }

    public sealed class SeasonRequest
    {
        public int TvdbId { get; set; }

        public int Season { get; set; }
    }

    public sealed class SeerrTestRequest
    {
        public string? Url { get; set; }

        public string? ApiKey { get; set; }
    }
}
