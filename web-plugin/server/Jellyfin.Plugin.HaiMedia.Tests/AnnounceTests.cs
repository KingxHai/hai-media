using Jellyfin.Plugin.HaiMedia.Announce;
using Xunit;

namespace Jellyfin.Plugin.HaiMedia.Tests;

public class AnnounceTests
{
    private static readonly DateTimeOffset T0 = new(2026, 12, 1, 12, 0, 0, TimeSpan.Zero);

    private static Announcement A(string id, int minute, bool sticky = false, DateTimeOffset? until = null) => new(id, id, "text", sticky, T0.AddMinutes(minute), until, null);

    [Fact]
    public void ClosedOnlyForThatUser()
    {
        var l = AnnounceLogic.Close(new[] { A("a", 0), A("b", 1) }, "a", "sam");
        l = AnnounceLogic.Close(l, "a", "sam");
        Assert.Equal(new[] { "b" }, AnnounceLogic.ForUser(l, "sam", T0).Select(x => x.Id));
        Assert.Equal(new[] { "b", "a" }, AnnounceLogic.ForUser(l, "alex", T0).Select(x => x.Id));
        Assert.Single(l[0].ClosedBy!);
    }

    [Fact]
    public void StickyStaysAndComesFirst()
    {
        var l = AnnounceLogic.Close(new[] { A("s", 0, sticky: true), A("b", 1) }, "s", "sam");
        Assert.Equal(new[] { "s", "b" }, AnnounceLogic.ForUser(l, "sam", T0).Select(x => x.Id));
    }

    [Fact]
    public void EndedIsGone()
    {
        var l = new[] { A("a", 0, until: T0.AddHours(1)) };
        Assert.Single(AnnounceLogic.ForUser(l, "sam", T0.AddMinutes(59)));
        Assert.Empty(AnnounceLogic.ForUser(l, "sam", T0.AddHours(1)));
        Assert.Equal(new[] { "b" }, AnnounceLogic.Add(l, A("b", 90), T0.AddHours(2)).Select(x => x.Id));
    }

    [Fact]
    public void KeepsTheLastTwenty()
    {
        var l = new List<Announcement>();
        for (var i = 0; i < 25; i++) l = AnnounceLogic.Add(l, A("m" + i, i), T0);
        Assert.Equal(AnnounceLogic.MaxCount, l.Count);
        Assert.Equal("m24", l[0].Id);
    }

    [Fact]
    public void ChecksInput()
    {
        Assert.NotNull(AnnounceLogic.Problem(" ", null, null, T0));
        Assert.NotNull(AnnounceLogic.Problem(new string('x', 81), "", null, T0));
        Assert.NotNull(AnnounceLogic.Problem("x", new string('x', 501), null, T0));
        Assert.NotNull(AnnounceLogic.Problem("x", "y", T0, T0));
        Assert.Null(AnnounceLogic.Problem("x", null, T0.AddMinutes(1), T0));
    }
}
