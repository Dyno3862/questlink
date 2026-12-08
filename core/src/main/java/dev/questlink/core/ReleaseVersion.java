package dev.questlink.core;
import java.util.regex.*;
/** Only explicit major.minor.patch release tags participate in update ordering. */
public final class ReleaseVersion implements Comparable<ReleaseVersion> {
    private final int major,minor,patch;
    private ReleaseVersion(int a,int b,int c){major=a;minor=b;patch=c;}
    public static ReleaseVersion parse(String value){Matcher match=Pattern.compile("v?([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})").matcher(value);if(!match.matches())throw new IllegalArgumentException("Unsupported release version");return new ReleaseVersion(Integer.parseInt(match.group(1)),Integer.parseInt(match.group(2)),Integer.parseInt(match.group(3)));}
    @Override public int compareTo(ReleaseVersion other){int result=Integer.compare(major,other.major);if(result==0)result=Integer.compare(minor,other.minor);return result==0?Integer.compare(patch,other.patch):result;}
}
