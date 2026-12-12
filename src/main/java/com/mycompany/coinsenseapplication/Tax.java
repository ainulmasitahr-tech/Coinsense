package com.mycompany.coinsenseapplication;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Tax {
    private final Properties config = new Properties();
    record Additional(long approvedDonations, int minorChildren, int qualifyingHigherEducationChildren, boolean spouseRebate) {}
    record Band(String range, int rate, long taxable, long tax) {}
    record Estimate(long chargeable, long beforeRelief, long rebate, long annual, List<Band> bands) {
        long monthly() { return Finance.divide(annual, 12); }
    }

    Tax() {
        try (var input = Tax.class.getResourceAsStream("/tax.properties")) {
            config.load(new InputStreamReader(Objects.requireNonNull(input), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Tax configuration is unavailable.", e);
        }
    }

    List<String> years() { return List.of(config.getProperty("years").split(",")); }

    Map<String, Long> reliefs(String year) {
        Map<String, Long> limits = new LinkedHashMap<>();
        for (String row : config.getProperty(year + ".reliefs").split("\\|")) {
            String[] fields = row.split(":");
            limits.put(fields[0], Long.parseLong(fields[1]) * 100);
        }
        return limits;
    }

    Estimate estimate(String year, long annual, Map<String, Long> claims, long zakat) {
        return estimate(year, annual, claims, zakat, new Additional(0, 0, 0, false));
    }

    Estimate estimate(String year, long annual, Map<String, Long> claims, long zakat, Additional extra) {
        if (!years().contains(year) || annual < 0 || zakat < 0) {
            throw new IllegalArgumentException("Choose a verified assessment year and enter valid amounts.");
        }
        var limits = reliefs(year);
        long relief = 0;
        for (var claim : claims.entrySet()) {
            if (!limits.containsKey(claim.getKey()) || claim.getValue() < 0 || claim.getValue() > limits.get(claim.getKey())) {
                throw new IllegalArgumentException("Check the eligible claim and limit for " + claim.getKey() + ".");
            }
            relief += claim.getValue();
        }
        if (extra.approvedDonations < 0 || extra.minorChildren < 0 || extra.minorChildren > 100
                || extra.qualifyingHigherEducationChildren < 0 || extra.qualifyingHigherEducationChildren > 100) {
            throw new IllegalArgumentException("Enter valid eligible donations and child counts.");
        }
        long donations = Math.min(extra.approvedDonations, annual * setting("donation.percent") / 100);
        relief += extra.minorChildren * setting("child.minor") * 100;
        relief += extra.qualifyingHigherEducationChildren * setting("child.higherEducation") * 100;
        long chargeable = Math.max(0, annual - donations - relief);
        List<Band> bands = bands(year, chargeable);
        long gross = bands.stream().mapToLong(Band::tax).sum();
        long individual = claims.getOrDefault("Individual and dependants", 0L) > 0
                && chargeable <= setting("rebate.threshold") * 100
                ? setting("rebate.individual") * 100 : 0;
        long spouse = extra.spouseRebate && chargeable <= setting("rebate.threshold") * 100
                ? setting("rebate.spouse") * 100 : 0;
        long rebate = Math.min(gross, individual + spouse + zakat);
        return new Estimate(chargeable, bands(year, annual).stream().mapToLong(Band::tax).sum(),
                rebate, gross - rebate, bands);
    }

    private long setting(String key) { return Long.parseLong(config.getProperty(key)); }

    private List<Band> bands(String year, long chargeable) {
        long lower = 0;
        List<Band> result = new ArrayList<>();
        for (String row : config.getProperty(year + ".bands").split(",")) {
            String[] fields = row.split(":");
            long upper = fields[0].equals("*") ? Long.MAX_VALUE : Long.parseLong(fields[0]) * 100;
            int rate = Integer.parseInt(fields[1]);
            long taxable = Math.max(0, Math.min(chargeable, upper) - lower);
            if (taxable > 0) {
                String range = upper == Long.MAX_VALUE ? "Above " + Finance.decimal(lower)
                        : Finance.decimal(lower) + " to " + Finance.decimal(upper);
                result.add(new Band(range, rate, taxable, Finance.divide(taxable * rate, 100)));
            }
            lower = upper;
        }
        return List.copyOf(result);
    }
}
