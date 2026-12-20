namespace Jellyfin.Plugin.HaiMedia.Injection;

/// <summary>Payload File Transformation passes to the callback ({ "contents": "…" }).</summary>
public class TransformPayload
{
    public string? Contents { get; set; }
}

/// <summary>Adds hm.css + hm-core.js to jellyfin-web's index.html. hm-core.js loads the feature modules itself.</summary>
public static class IndexTransformer
{
    public const string Marker = "<!-- hai-media -->";

    public static string Transform(TransformPayload payload) => Inject(payload.Contents ?? string.Empty, Plugin.AssetVersion);

    public static string Inject(string html, string version)
    {
        if (html.Contains(Marker, StringComparison.Ordinal))
        {
            return html;
        }

        // Relative to /web/index.html, so it also works behind a base URL (/jellyfin/web/ → /jellyfin/HaiMedia/web/).
        var tags = $"{Marker}<link rel=\"stylesheet\" href=\"../HaiMedia/web/hm.css?v={version}\">"
                   + $"<script defer src=\"../HaiMedia/web/hm-core.js?v={version}\"></script>";
        var i = html.IndexOf("</head>", StringComparison.OrdinalIgnoreCase);
        return i < 0 ? html + tags : html.Insert(i, tags);
    }
}
