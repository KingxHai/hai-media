using System.Reflection;
using System.Security.Cryptography;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HaiMedia;

/// <summary>Browser files embedded from web-plugin/web as resources named "HaiMedia.web.&lt;file&gt;".</summary>
public static partial class WebAssets
{
    private const string Prefix = "HaiMedia.web.";
    private static readonly Assembly Asm = typeof(WebAssets).Assembly;
    private static readonly Lazy<string> LazyVersion = new(ComputeVersion);

    /// <summary>Gets "assemblyVersion-hash" of all embedded web files (changes on every content change).</summary>
    public static string Version => LazyVersion.Value;

    /// <summary>Gets the file names of all embedded web files.</summary>
    public static IReadOnlyList<string> Files { get; } = Asm.GetManifestResourceNames()
        .Where(n => n.StartsWith(Prefix, StringComparison.Ordinal))
        .Select(n => n[Prefix.Length..])
        .OrderBy(n => n, StringComparer.Ordinal)
        .ToList();

    [GeneratedRegex("^[a-z0-9][a-z0-9.-]{0,63}\\.(js|css|svg)$")]
    private static partial Regex SafeName();

    public static bool Exists(string file) => SafeName().IsMatch(file) && Files.Contains(file);

    public static Stream? Open(string file) => Exists(file) ? Asm.GetManifestResourceStream(Prefix + file) : null;

    public static string ContentType(string file) => Path.GetExtension(file) switch
    {
        ".js" => "application/javascript; charset=utf-8",
        ".css" => "text/css; charset=utf-8",
        ".svg" => "image/svg+xml",
        _ => "application/octet-stream",
    };

    /// <summary>Feature modules: hm-&lt;id&gt;.js, except the core itself.</summary>
    public static IEnumerable<string> ModuleIds() => Files
        .Where(f => f.StartsWith("hm-", StringComparison.Ordinal) && f.EndsWith(".js", StringComparison.Ordinal) && f != "hm-core.js" && f != "hm-seerr.js") // hm-seerr.js = gedeelde helper, de modules laden hem zelf
        .Select(f => f[3..^3]);

    private static string ComputeVersion()
    {
        using var sha = SHA256.Create();
        foreach (var f in Files)
        {
            using var s = Asm.GetManifestResourceStream(Prefix + f)!;
            using var ms = new MemoryStream();
            s.CopyTo(ms);
            var b = ms.ToArray();
            sha.TransformBlock(b, 0, b.Length, null, 0);
        }

        sha.TransformFinalBlock([], 0, 0);
        var v = Asm.GetName().Version?.ToString(3) ?? "0";
        return v + "-" + Convert.ToHexString(sha.Hash!)[..8].ToLowerInvariant();
    }
}
