package deedleague.infra;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static deedleague.infra.Infra.DATABASE_TYPE;
import static deedleague.infra.Infra.INSTANCE_TYPE;
import static deedleague.infra.Infra.STATIC_IP_TYPE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Static checks of the CloudFormation template infra/deedleague.yaml. */
class TemplateTest {

    private static String str(Object o) {
        return String.valueOf(o);
    }

    // @spec INFRA-STACK-001
    @Test
    @SuppressWarnings("unchecked")
    void declaresExactlyTheThreeLightsailResources() {
        Map<String, Integer> counts = new TreeMap<>();
        Infra.resources().values().forEach(r ->
                counts.merge(str(((Map<String, Object>) r).get("Type")), 1, Integer::sum));
        assertEquals(Map.of(INSTANCE_TYPE, 1, STATIC_IP_TYPE, 1, DATABASE_TYPE, 1), counts);
    }

    // @spec INFRA-STACK-002
    @Test
    void declaresExactlyFourParameters() {
        assertEquals(Set.of("InstanceGeneration", "DomainName", "AdminSshPublicKey", "DeploySshPublicKey"),
                Infra.parameters().keySet());
    }

    // @spec INFRA-STACK-003
    @Test
    void placesInstanceAndDatabaseInEuWest2a() {
        assertEquals("eu-west-2a", str(Infra.props(INSTANCE_TYPE).get("AvailabilityZone")));
        assertEquals("eu-west-2a", str(Infra.props(DATABASE_TYPE).get("AvailabilityZone")));
    }

    // @spec INFRA-STACK-004
    @Test
    void instanceUsesSmallBundleAndUbuntu2404() {
        Map<String, Object> p = Infra.props(INSTANCE_TYPE);
        assertEquals("small_3_0", str(p.get("BundleId")));
        assertEquals("ubuntu_24_04", str(p.get("BlueprintId")));
    }

    // @spec INFRA-STACK-005
    @Test
    void instanceNameIncludesGeneration() {
        assertEquals(Map.of("Fn::Sub", "deedleague-app-${InstanceGeneration}"),
                Infra.props(INSTANCE_TYPE).get("InstanceName"));
    }

    // @spec INFRA-STACK-006
    @Test
    @SuppressWarnings("unchecked")
    void enablesDailyAutoSnapshotAt0100Utc() {
        List<Map<String, Object>> addOns = (List<Map<String, Object>>) Infra.props(INSTANCE_TYPE).get("AddOns");
        assertNotNull(addOns, "instance has no AddOns");
        Map<String, Object> snapshot = addOns.stream()
                .filter(a -> "AutoSnapshot".equals(a.get("AddOnType")))
                .findFirst().orElseThrow(() -> new AssertionError("no AutoSnapshot add-on"));
        assertEquals("Enabled", str(snapshot.get("Status")));
        Map<String, Object> request = (Map<String, Object>) snapshot.get("AutoSnapshotAddOnRequest");
        assertNotNull(request, "AutoSnapshot add-on has no AutoSnapshotAddOnRequest");
        assertEquals("01:00", str(request.get("SnapshotTimeOfDay")),
                "snapshot time must be the quoted string \"01:00\"");
    }

    // @spec INFRA-STACK-007
    @Test
    void staticIpIsNamedAndAttachedToInstance() {
        Map<String, Object> p = Infra.props(STATIC_IP_TYPE);
        assertEquals("deedleague-ip", str(p.get("StaticIpName")));
        assertEquals(Map.of("Ref", Infra.logicalIdOf(INSTANCE_TYPE)), p.get("AttachedTo"));
    }

    // @spec INFRA-STACK-008
    @Test
    void databaseNameBundleAndBlueprint() {
        Map<String, Object> p = Infra.props(DATABASE_TYPE);
        assertEquals("deedleague-db", str(p.get("RelationalDatabaseName")));
        assertEquals("micro_2_0", str(p.get("RelationalDatabaseBundleId")));
        assertEquals("postgres_18", str(p.get("RelationalDatabaseBlueprintId")));
    }

    // @spec INFRA-STACK-009
    @Test
    void databaseMasterNameAndUser() {
        Map<String, Object> p = Infra.props(DATABASE_TYPE);
        assertEquals("deedleague", str(p.get("MasterDatabaseName")));
        assertEquals("deedleague", str(p.get("MasterUsername")));
    }

    // @spec INFRA-STACK-010
    @Test
    void databaseIsNotPubliclyAccessible() {
        assertEquals(Boolean.FALSE, Infra.props(DATABASE_TYPE).get("PubliclyAccessible"));
    }

    // @spec INFRA-STACK-011
    @Test
    void databaseBackupsEnabledWithWindow() {
        Map<String, Object> p = Infra.props(DATABASE_TYPE);
        assertEquals(Boolean.TRUE, p.get("BackupRetention"));
        assertEquals("02:00-02:30", str(p.get("PreferredBackupWindow")));
    }

    // @spec INFRA-STACK-012
    @Test
    void databaseMaintenanceWindow() {
        assertEquals("sun:03:30-sun:04:00",
                str(Infra.props(DATABASE_TYPE).get("PreferredMaintenanceWindow")).toLowerCase());
    }

    // @spec INFRA-STACK-013
    @Test
    void databaseIsRetainedOnDeleteAndReplace() {
        Map<String, Object> db = Infra.resource(DATABASE_TYPE);
        assertEquals("Retain", str(db.get("DeletionPolicy")));
        assertEquals("Retain", str(db.get("UpdateReplacePolicy")));
    }

    // @spec INFRA-STACK-015
    @Test
    @SuppressWarnings("unchecked")
    void domainNameIsRequiredAndNonEmpty() {
        Map<String, Object> domain = (Map<String, Object>) Infra.parameters().get("DomainName");
        assertNotNull(domain, "no DomainName parameter");
        assertFalse(domain.containsKey("Default"), "DomainName must have no default");
        assertEquals("1", str(domain.get("MinLength")));
    }

    // @spec INFRA-NET-001
    @Test
    @SuppressWarnings("unchecked")
    void opensOnlyPorts22_80_443OnIpv4AndIpv6() {
        Map<String, Object> networking = (Map<String, Object>) Infra.props(INSTANCE_TYPE).get("Networking");
        assertNotNull(networking, "instance has no Networking");
        List<Map<String, Object>> ports = (List<Map<String, Object>>) networking.get("Ports");
        assertNotNull(ports, "instance Networking has no Ports");
        Map<Integer, Map<String, Object>> byPort = new HashMap<>();
        for (Map<String, Object> port : ports) {
            assertEquals(str(port.get("FromPort")), str(port.get("ToPort")), "each rule must open a single port");
            byPort.put(Integer.valueOf(str(port.get("FromPort"))), port);
        }
        assertEquals(Set.of(22, 80, 443), byPort.keySet());
        byPort.forEach((n, port) -> {
            assertEquals("tcp", str(port.get("Protocol")), "port " + n);
            assertEquals(List.of("0.0.0.0/0"), port.get("Cidrs"), "port " + n + " IPv4");
            assertEquals(List.of("::/0"), port.get("Ipv6Cidrs"), "port " + n + " IPv6");
        });
    }

    // @spec INFRA-SEC-001
    @Test
    void containsNoSecretValues() {
        String text = Infra.read(Infra.TEMPLATE);
        assertFalse(text.contains("PRIVATE KEY"), "template contains a private key");
        List<String> offending = new ArrayList<>();
        collectSecretKeys(Infra.template(), "", offending);
        assertTrue(offending.isEmpty(), "template sets secret-looking keys: " + offending);
    }

    private static final Pattern SECRET_KEY = Pattern.compile("(?i).*(password|secret|privatekey|private_key).*");

    @SuppressWarnings("unchecked")
    private static void collectSecretKeys(Object node, String path, List<String> out) {
        if (node instanceof Map<?, ?> m) {
            ((Map<String, Object>) m).forEach((k, v) -> {
                String here = path + "/" + k;
                if (SECRET_KEY.matcher(k).matches()) {
                    out.add(here);
                }
                collectSecretKeys(v, here, out);
            });
        } else if (node instanceof List<?> l) {
            for (int i = 0; i < l.size(); i++) {
                collectSecretKeys(l.get(i), path + "[" + i + "]", out);
            }
        }
    }

    // @spec INFRA-SEC-002
    @Test
    void doesNotSetDatabaseMasterPassword() {
        assertFalse(Infra.props(DATABASE_TYPE).containsKey("MasterUserPassword"));
    }
}
