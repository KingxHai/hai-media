namespace Jellyfin.Plugin.HaiMedia.Announce;

/// <summary>A message from the administrator to everyone on this server. Sticky = viewers can't close it.</summary>
public sealed record Announcement(string Id, string Title, string Text, bool Sticky, DateTimeOffset CreatedAt, DateTimeOffset? Until, List<string>? ClosedBy);

/// <summary>Pure rules for announcements (unit-tested); <see cref="AnnounceStore"/> keeps them on disk.</summary>
public static class AnnounceLogic
{
    public const int MaxTitle = 80;
    public const int MaxText = 500;
    public const int MaxCount = 20;

    /// <summary>Why this can't be posted (English, for the API answer), or null when it's fine.</summary>
    public static string? Problem(string? title, string? text, DateTimeOffset? until, DateTimeOffset now)
    {
        if (string.IsNullOrWhiteSpace(title) && string.IsNullOrWhiteSpace(text)) return "Write a title or a text.";
        if ((title?.Trim().Length ?? 0) > MaxTitle) return $"The title can be {MaxTitle} characters at most.";
        if ((text?.Trim().Length ?? 0) > MaxText) return $"The text can be {MaxText} characters at most.";
        if (until is { } u && u <= now) return "The end date has already passed.";
        return null;
    }

    public static bool IsActive(Announcement a, DateTimeOffset now) => a.Until is not { } u || u > now;

    /// <summary>What this user should see now: active and not closed, sticky first, then newest.</summary>
    public static List<Announcement> ForUser(IEnumerable<Announcement> all, string userId, DateTimeOffset now)
        => all.Where(a => IsActive(a, now) && (a.Sticky || a.ClosedBy?.Contains(userId) != true))
            .OrderByDescending(a => a.Sticky).ThenByDescending(a => a.CreatedAt).ToList();

    /// <summary>Newest first; ended ones go, and only the last <see cref="MaxCount"/> are kept.</summary>
    public static List<Announcement> Add(IEnumerable<Announcement> all, Announcement a, DateTimeOffset now)
        => all.Where(x => IsActive(x, now)).Prepend(a).OrderByDescending(x => x.CreatedAt).Take(MaxCount).ToList();

    /// <summary>Close it for one user (on all their devices). Sticky ones stay.</summary>
    public static List<Announcement> Close(IEnumerable<Announcement> all, string id, string userId)
        => all.Select(a => a.Id != id || a.Sticky || a.ClosedBy?.Contains(userId) == true ? a
            : a with { ClosedBy = new List<string>(a.ClosedBy ?? new()) { userId } }).ToList();

    public static List<Announcement> Remove(IEnumerable<Announcement> all, string id) => all.Where(a => a.Id != id).ToList();
}
