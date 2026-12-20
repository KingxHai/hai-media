namespace Jellyfin.Plugin.HaiMedia.Done;

/// <summary>One user's "done with it / may be deleted" mark on a movie or series.</summary>
public sealed record DoneMark(string ItemId, string UserId, string UserName, DateTimeOffset MarkedAt);

/// <summary>Per title: who marked it, newest first.</summary>
public sealed record DoneGroup(string ItemId, IReadOnlyList<DoneMark> Marks)
{
    public DateTimeOffset Latest => Marks.Count == 0 ? DateTimeOffset.MinValue : Marks.Max(m => m.MarkedAt);
}

/// <summary>Pure rules for the "done" marks (unit-tested); <see cref="DoneStore"/> keeps them on disk.</summary>
public static class DoneLogic
{
    /// <summary>Normalised item id: 32 hex chars, lower case, no dashes. Null when it isn't a Jellyfin id.</summary>
    public static string? NormaliseId(string? id)
    {
        if (string.IsNullOrWhiteSpace(id) || !Guid.TryParse(id, out var g)) return null;
        return g.ToString("N");
    }

    /// <summary>Marks after [userId] (un)marks [itemId]. Marking again keeps the first date.</summary>
    public static List<DoneMark> Set(IEnumerable<DoneMark> marks, string itemId, string userId, string userName, bool done, DateTimeOffset now)
    {
        var list = marks.Where(m => !(m.ItemId == itemId && m.UserId == userId)).ToList();
        if (done)
        {
            var old = marks.FirstOrDefault(m => m.ItemId == itemId && m.UserId == userId);
            list.Add(old is null ? new DoneMark(itemId, userId, userName, now) : old with { UserName = userName });
        }

        return list;
    }

    public static List<string> ForUser(IEnumerable<DoneMark> marks, string userId)
        => marks.Where(m => m.UserId == userId).Select(m => m.ItemId).Distinct().ToList();

    /// <summary>Admin list: titles marked by the most people first, then the most recently marked.</summary>
    public static List<DoneGroup> Group(IEnumerable<DoneMark> marks)
        => marks.GroupBy(m => m.ItemId)
            .Select(g => new DoneGroup(g.Key, g.OrderByDescending(m => m.MarkedAt).ToList()))
            .OrderByDescending(g => g.Marks.Count).ThenByDescending(g => g.Latest)
            .ToList();

    public static List<DoneMark> Clear(IEnumerable<DoneMark> marks, string itemId) => marks.Where(m => m.ItemId != itemId).ToList();

    /// <summary>Drop marks of titles that no longer exist (deleted from the library).</summary>
    public static List<DoneMark> Prune(IEnumerable<DoneMark> marks, Func<string, bool> exists)
        => marks.Where(m => exists(m.ItemId)).ToList();
}
