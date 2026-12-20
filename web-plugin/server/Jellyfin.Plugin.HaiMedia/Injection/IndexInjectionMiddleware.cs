using System.Text;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HaiMedia.Injection;

/// <summary>
/// Adds the Hai Media tags to jellyfin-web's index.html at request time, without File Transformation
/// (same approach as Jellyfin Enhanced). File Transformation, when present, may already have injected them:
/// the marker check makes sure the tags are never added twice.
/// </summary>
public class IndexInjectionMiddleware
{
    private readonly RequestDelegate _next;
    private readonly ILogger<IndexInjectionMiddleware> _logger;
    private static int _logged;

    public static bool Active { get; private set; }

    public IndexInjectionMiddleware(RequestDelegate next, ILogger<IndexInjectionMiddleware> logger)
    {
        _next = next;
        _logger = logger;
    }

    public static bool IsIndexRequest(HttpRequest r)
    {
        if (!HttpMethods.IsGet(r.Method)) return false;
        var p = r.Path.Value ?? string.Empty;
        return p.EndsWith("/web/index.html", StringComparison.OrdinalIgnoreCase)
               || p.EndsWith("/web/", StringComparison.OrdinalIgnoreCase)
               || p.EndsWith("/web", StringComparison.OrdinalIgnoreCase);
    }

    public async Task InvokeAsync(HttpContext ctx)
    {
        if (!IsIndexRequest(ctx.Request))
        {
            await _next(ctx).ConfigureAwait(false);
            return;
        }

        // Plain HTML from the static file handler: no compression, no 304 (we change the bytes).
        ctx.Request.Headers.Remove("Accept-Encoding");
        ctx.Request.Headers.Remove("If-None-Match");
        ctx.Request.Headers.Remove("If-Modified-Since");
        var original = ctx.Response.Body;
        await using var buffer = new MemoryStream();
        ctx.Response.Body = buffer;
        try
        {
            await _next(ctx).ConfigureAwait(false);
            buffer.Position = 0;
            var isHtml = ctx.Response.StatusCode == 200
                         && (ctx.Response.ContentType?.Contains("text/html", StringComparison.OrdinalIgnoreCase) ?? false)
                         && string.IsNullOrEmpty(ctx.Response.Headers.ContentEncoding);
            if (!isHtml)
            {
                ctx.Response.Body = original;
                await buffer.CopyToAsync(original).ConfigureAwait(false);
                return;
            }

            var html = await new StreamReader(buffer, Encoding.UTF8).ReadToEndAsync().ConfigureAwait(false);
            var output = html.Contains("HaiMedia/web/hm-core.js", StringComparison.Ordinal)
                ? html
                : IndexTransformer.Inject(html, Plugin.AssetVersion);
            if (!ReferenceEquals(output, html) && Interlocked.Exchange(ref _logged, 1) == 0)
            {
                _logger.LogInformation("Hai Media: index.html injected at request time (assets {Version})", Plugin.AssetVersion);
            }

            Active = true;
            var bytes = Encoding.UTF8.GetBytes(output);
            ctx.Response.Body = original;
            ctx.Response.Headers.Remove("ETag");
            ctx.Response.Headers.Remove("Last-Modified");
            ctx.Response.Headers.CacheControl = "no-cache";
            ctx.Response.ContentLength = bytes.Length;
            await original.WriteAsync(bytes).ConfigureAwait(false);
        }
        finally
        {
            ctx.Response.Body = original;
        }
    }
}

/// <summary>Puts <see cref="IndexInjectionMiddleware"/> at the front of Jellyfin's pipeline.</summary>
public class IndexInjectionStartupFilter : IStartupFilter
{
    public Action<IApplicationBuilder> Configure(Action<IApplicationBuilder> next) => app =>
    {
        app.UseMiddleware<IndexInjectionMiddleware>();
        next(app);
    };
}
