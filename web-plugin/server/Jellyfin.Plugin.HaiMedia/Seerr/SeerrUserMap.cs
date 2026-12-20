using System.Text.Json;

namespace Jellyfin.Plugin.HaiMedia.Seerr;

/// <summary>Maps Jellyfin user ids to Seerr user ids using Seerr's /api/v1/user list.</summary>
public static class SeerrUserMap
{
    /// <summary>Jellyfin ids appear with and without dashes and in either case; compare them as 32 lowercase hex chars.</summary>
    public static string Normalize(string? id) => (id ?? string.Empty).Replace("-", string.Empty, StringComparison.Ordinal).Trim().ToLowerInvariant();

    /// <summary>Reads one page of GET /api/v1/user ({ pageInfo, results: [{ id, jellyfinUserId, … }] }) into the map.</summary>
    /// <returns>The number of users on the page.</returns>
    public static int AddPage(JsonElement page, IDictionary<string, int> map)
    {
        if (!page.TryGetProperty("results", out var results) || results.ValueKind != JsonValueKind.Array)
        {
            return 0;
        }

        var n = 0;
        foreach (var u in results.EnumerateArray())
        {
            n++;
            if (!u.TryGetProperty("id", out var idEl) || !idEl.TryGetInt32(out var seerrId))
            {
                continue;
            }

            if (u.TryGetProperty("jellyfinUserId", out var jf) && jf.ValueKind == JsonValueKind.String)
            {
                var key = Normalize(jf.GetString());
                if (key.Length > 0)
                {
                    map[key] = seerrId;
                }
            }
        }

        return n;
    }

    public static int? Find(IReadOnlyDictionary<string, int> map, string jellyfinUserId)
        => map.TryGetValue(Normalize(jellyfinUserId), out var id) ? id : null;
}
