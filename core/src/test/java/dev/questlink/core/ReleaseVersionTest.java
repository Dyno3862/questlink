package dev.questlink.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseVersionTest {
    @Test public void comparesNumericVersions(){assertTrue(ReleaseVersion.parse("v0.3.0").compareTo(ReleaseVersion.parse("0.2.9"))>0);assertTrue(ReleaseVersion.parse("0.10.0").compareTo(ReleaseVersion.parse("0.9.99"))>0);assertEquals(0,ReleaseVersion.parse("v0.3.0").compareTo(ReleaseVersion.parse("0.3.0")));}
    @Test public void rejectsMalformedVersions(){for(String value:new String[]{"latest","1.2","1.2.3.4","-1.2.3","9999999.0.0","v0.3.0/evil"})assertThrows(IllegalArgumentException.class,()->ReleaseVersion.parse(value));}
}
