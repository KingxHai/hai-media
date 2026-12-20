using Jellyfin.Plugin.HaiMedia.Done;
using Xunit;

namespace Jellyfin.Plugin.HaiMedia.Tests;

public class DoneTests
{
    private static readonly DateTimeOffset T0 = new(2026, 12, 1, 12, 0, 0, TimeSpan.Zero);
    private const string A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private const string U1 = "11111111111111111111111111111111", U2 = "22222222222222222222222222222222";

    [Fact]
    public void NormalisesIds()
    {
        Assert.Equal(A, DoneLogic.NormaliseId("AAAAAAAA-AAAA-AAAA-AAAA-AAAAAAAAAAAA"));
        Assert.Null(DoneLogic.NormaliseId("../etc/passwd"));
        Assert.Null(DoneLogic.NormaliseId(null));
    }

    [Fact]
    public void MarkUnmarkAndKeepFirstDate()
    {
        var m = DoneLogic.Set(new List<DoneMark>(), A, U1, "Sam", true, T0);
        m = DoneLogic.Set(m, A, U1, "Sam", true, T0.AddDays(3));
        Assert.Single(m);
        Assert.Equal(T0, m[0].MarkedAt);
        m = DoneLogic.Set(m, A, U1, "Sam", false, T0.AddDays(4));
        Assert.Empty(m);
    }

    [Fact]
    public void GroupsMostMarksFirst()
    {
        var m = new List<DoneMark>
        {
            new(A, U1, "Sam", T0),
            new(B, U1, "Sam", T0.AddDays(5)),
            new(B, U2, "Alex", T0.AddDays(1)),
        };
        var g = DoneLogic.Group(m);
        Assert.Equal(B, g[0].ItemId);
        Assert.Equal(2, g[0].Marks.Count);
        Assert.Equal("Sam", g[0].Marks[0].UserName); // newest mark first
        Assert.Equal(new[] { A, B }, DoneLogic.ForUser(m, U1).OrderBy(x => x).ToArray());
    }

    [Fact]
    public void ClearAndPrune()
    {
        var m = new List<DoneMark> { new(A, U1, "Sam", T0), new(B, U2, "Alex", T0) };
        Assert.Single(DoneLogic.Clear(m, A));
        Assert.Equal(B, DoneLogic.Prune(m, id => id == B).Single().ItemId);
    }
}
