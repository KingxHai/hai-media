using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HaiMedia.Seerr;

/// <summary>Which Seerr API paths browsers may reach through the proxy (contract allow-list).</summary>
public static partial class SeerrPathPolicy
{
    private static readonly string[] ExactGet = ["search", "request", "request/count", "auth/me", "settings/public"];
    private static readonly string[] PrefixGet = ["discover", "movie", "tv", "collection", "genres"];

    [GeneratedRegex("^[A-Za-z0-9_-]{1,64}$")]
    private static partial Regex Segment();

    // Request management (admins only, see IsAdminOnly): approve / decline a pending request, retry a failed one.
    [GeneratedRegex("^request/[0-9]{1,9}/(approve|decline|retry)$")]
    private static partial Regex ManageRequest();

    // Library clean-up (admins only): remove a title from Radarr/Sonarr (".../file") or clear Seerr's data for it.
    [GeneratedRegex("^media/[0-9]{1,9}(/file)?$")]
    private static partial Regex ManageMedia();

    /// <summary>True for allowed paths that only Jellyfin administrators may use (request and media management).</summary>
    public static bool IsAdminOnly(string method, string path) =>
        (HttpMethods.IsPost(method) && ManageRequest().IsMatch(path)) || (HttpMethods.IsDelete(method) && ManageMedia().IsMatch(path));

    /// <summary>Returns the normalised path (no leading/trailing slash) when allowed, otherwise null.</summary>
    public static string? Check(string method, string? path)
    {
        if (string.IsNullOrEmpty(path))
        {
            return null;
        }

        var p = path.Trim('/');
        var segments = p.Split('/');
        if (segments.Length > 6 || segments.Any(s => !Segment().IsMatch(s)))
        {
            return null; // also rejects "..", "%2e", "\\", empty segments ("//") and encoded characters
        }

        if (HttpMethods.IsGet(method))
        {
            if (ExactGet.Contains(p, StringComparer.Ordinal))
            {
                return p;
            }

            return segments.Length >= 2 && PrefixGet.Contains(segments[0], StringComparer.Ordinal) ? p : null;
        }

        if (HttpMethods.IsPost(method))
        {
            // "issue" = report a problem with available media (Jellyseerr checks the user's CREATE_ISSUES right)
            return p == "request" || p == "issue" || ManageRequest().IsMatch(p) ? p : null;
        }

        if (HttpMethods.IsDelete(method))
        {
            return ManageMedia().IsMatch(p) ? p : null;
        }

        return null;
    }

    private static class HttpMethods
    {
        public static bool IsGet(string m) => string.Equals(m, "GET", StringComparison.OrdinalIgnoreCase);

        public static bool IsPost(string m) => string.Equals(m, "POST", StringComparison.OrdinalIgnoreCase);

        public static bool IsDelete(string m) => string.Equals(m, "DELETE", StringComparison.OrdinalIgnoreCase);
    }
}
