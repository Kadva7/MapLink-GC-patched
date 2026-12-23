/*
 *    This file is part of the Map Link mod
 *    licensed under the GNU GPL v3 License.
 *    (some parts of this file are originally from "RemotePlayers" by ewpratten)
 *
 *    Copyright (C) 2024 - 2026  Leander Knüttel and contributors
 *
 *    This program is free software: you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation, either version 3 of the License, or
 *    (at your option) any later version.
 *
 *    This program is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.the_build_craft.maplink.common.connections;

import de.the_build_craft.maplink.common.*;
import de.the_build_craft.maplink.common.clientMapHandlers.ClientMapHandler;
import de.the_build_craft.maplink.common.configurations.DynmapConfiguration;
import de.the_build_craft.maplink.common.level.AreaSelection;
import de.the_build_craft.maplink.common.mapUpdates.DynmapMarkerUpdate;
import de.the_build_craft.maplink.common.mapUpdates.DynmapPlayerUpdate;
import de.the_build_craft.maplink.common.waypoints.*;
import de.the_build_craft.maplink.common.wrappers.Utils;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.the_build_craft.maplink.common.CommonModConfig.*;
import static de.the_build_craft.maplink.common.configurations.DynmapConfiguration.*;

/**
 * Represents a connection to a dynmap server
 *
 * @author ewpratten
 * @author Leander Knüttel
 * @author eatmyvenom
 * @version 20.09.2026
 */
public class DynmapConnection extends MapConnection {
    private String markerStringTemplate = "";
    private String updateUrlTemplate = "";
    public String firstWorldName = "";
    public List<String> worldNames = new ArrayList<>(0);
    public World[] worlds = new World[0];

    private String lastMarkerDimension = "";
    private int lastMarkerHash;
    private int lastAreaMarkerHash;
    private final List<Position> positions = new ArrayList<>();
    private final List<AreaMarker> areaMarkers = new ArrayList<>();



    public DynmapConnection(ModConfig.ServerEntry serverEntry, UpdateTask updateTask) throws IOException {
        super(serverEntry);
        try {
            generateLink(serverEntry, true);
        }
        catch (Exception a){
            try {
                generateLink(serverEntry, false);
            }
            catch (Exception b){
                b.addSuppressed(a);
                if (!updateTask.linkBrokenErrorWasShown){
                    updateTask.linkBrokenErrorWasShown = true;
                    Utils.sendErrorToClientChat("[" + AbstractModInitializer.MOD_NAME + "]: Error: Your Dynmap link is broken!");
                }
                throw b;
            }
        }
    }

    public DynmapConnection(ModConfig.ServerEntry serverEntry, String baseURL, String config, boolean partOfLifeAtlas) throws IOException {
        super(serverEntry);
        generateLinkWithConfig(baseURL, config);
        this.partOfLiveAtlas = partOfLifeAtlas;
    }

    private void generateLink(ModConfig.ServerEntry serverEntry, boolean useHttps) throws IOException {
        String baseURL = getBaseURL(serverEntry, useHttps);

        try{
            // test if the link is already the correct get-request
            queryURL = URI.create(HTTP.escapeString(serverEntry.link)).toURL();
            // Test the url
            this.getPlayerPositions();

            if (config.general.debugMode){
                Utils.sendToClientChat(("got link with method 1 | overwrite mode active!"));
            }
        }
        catch (Exception a){
            try{
                // get config.js
                String mapConfig = HTTP.makeTextHttpRequest(URI.create(baseURL + "/standalone/config.js").toURL());

                generateLinkWithConfig(baseURL, mapConfig);

                if (config.general.debugMode){
                    Utils.sendToClientChat("got link with method 2 | that is good!");
                }
            }
            catch (Exception b){
                try{
                    onlineMapConfigLink = baseURL + "/up/configuration";

                    setWorldNames();

                    // Build the url
                    updateUrlTemplate = baseURL + "/up/world/{world}/";
                    queryURL = URI.create(updateUrlTemplate.replace("{world}", firstWorldName)).toURL();
                    markerStringTemplate = baseURL + "/tiles/_markers_/marker_{world}.json";

                    // Test the url
                    this.getPlayerPositions();

                    if (config.general.debugMode){
                        Utils.sendErrorToClientChat("got link with method 3 instead of 2 | please report this on github!");
                    }
                }
                catch (Exception ignored){
                    onlineMapConfigLink = baseURL + "/standalone/dynmap_config.json?";

                    setWorldNames();

                    // Build the url
                    updateUrlTemplate = baseURL + "/standalone/world/{world}.json?";
                    queryURL = URI.create(updateUrlTemplate.replace("{world}", firstWorldName)).toURL();
                    markerStringTemplate = baseURL + "/tiles/_markers_/marker_{world}.json";

                    // Test the url
                    this.getPlayerPositions();

                    if (config.general.debugMode){
                        Utils.sendErrorToClientChat("got link with method 4 instead of 2 | please report this on github!");
                    }
                }
            }
        }

        AbstractModInitializer.LOGGER.info("new link: {}", queryURL);
        if (config.general.debugMode){
            Utils.sendToClientChat("new link: " + queryURL);
        }
    }

    public void generateLinkWithConfig(String baseURL, String mapConfig) throws IOException {
        int i = mapConfig.indexOf("configuration: ");
        int j = mapConfig.indexOf(",", i);

        AbstractModInitializer.LOGGER.info("mapConfig: {}", mapConfig);
        String substring = mapConfig.substring(i + 16, j - 1);
        if (substring.contains("?")){
            int k  = substring.indexOf("?");
            substring = substring.substring(0, k);
        }
        if (substring.contains("//")) {
            onlineMapConfigLink = HTTP.escapeString(substring);
        } else {
            if (!substring.startsWith("/")){
                substring = "/" + substring;
            }
            onlineMapConfigLink = HTTP.escapeString(baseURL + substring);
        }
        AbstractModInitializer.LOGGER.info("configuration link: {}", onlineMapConfigLink);

        setWorldNames();

        AbstractModInitializer.LOGGER.info("firstWorldName: {}", firstWorldName);

        i = mapConfig.indexOf("update: ");
        j = mapConfig.indexOf(",", i);
        String updateStringTemplate = mapConfig.substring(i + 9, j - 1).replace("{timestamp}", "1");
        AbstractModInitializer.LOGGER.info("updateStringTemplate: {}", updateStringTemplate);

        if (updateStringTemplate.contains("//")) {
            updateUrlTemplate = updateStringTemplate;
        } else {
            if (!updateStringTemplate.startsWith("/")){
                updateStringTemplate = "/" + updateStringTemplate;
            }
            updateUrlTemplate = baseURL + updateStringTemplate;
        }
        queryURL = URI.create(updateUrlTemplate.replace("{world}", firstWorldName)).toURL();

        AbstractModInitializer.LOGGER.info("url: {}", queryURL);

        i = mapConfig.indexOf("markers: ");
        int l = "markers: ".length() + 1;
        j = mapConfig.indexOf("'", i + l + 1);
        String markerSubstring = mapConfig.substring(i + l, j);
        if (markerSubstring.contains("//")) {
            markerStringTemplate = markerSubstring + "_markers_/marker_{world}.json";
        } else {
            if(!markerSubstring.startsWith("/")) {
                markerSubstring = "/" + markerSubstring;
            }
            markerStringTemplate = baseURL + markerSubstring + "_markers_/marker_{world}.json";
        }
        AbstractModInitializer.LOGGER.info("markerStringTemplate: {}", markerStringTemplate);

        Matcher matcher = Pattern.compile("tiles: *['\"]([^'\"]*)['\"]").matcher(mapConfig);
        if (matcher.find()) {
            tilesStringTemplate = matcher.group(1);
            if (!tilesStringTemplate.contains("//")) {
                if (!tilesStringTemplate.startsWith("/")) tilesStringTemplate = "/" + tilesStringTemplate;
                tilesStringTemplate = baseURL + tilesStringTemplate;
            }
            tilesStringTemplate += "{world}/{prefix}/{regionX}_{regionZ}/{z}_{chunkX}_{chunkZ}";
        }

        // Test the url
        this.getPlayerPositions();
    }

    private String formatWorldUrl(String template, String world) {
        String escapedWorld = HTTP.escapeString(world);
        String url = template.replace("{world}", escapedWorld);
        if (url.contains("{world}") || url.contains("%7Bworld%7D") || url.contains("%7bworld%7d")) {
            AbstractModInitializer.LOGGER.error("[formatWorldUrl] Could not replace {{world}} in template {} for world {}", template, world);
            throw new IllegalArgumentException("Unresolved Dynmap world placeholder in " + url);
        }
        return url;
    }

    private void setWorldNames() throws IOException {
        DynmapConfiguration dynmapConfiguration = HTTP.makeJSONHTTPRequest(URI.create(onlineMapConfigLink).toURL(), DynmapConfiguration.class);
        worlds = dynmapConfiguration.worlds;
        worldNames.clear();

        for (World world : worlds) {
            worldNames.add(HTTP.escapeString(world.name));
        }

        try {
            // Get the first world name. I know it seems random. Just trust me...
            firstWorldName = worldNames.getFirst();
        } catch (NoSuchElementException e) {
            AbstractModInitializer.LOGGER.error("firstWorldName name not found in worldNames. Configuration received {}", dynmapConfiguration);
            throw e;
        }

        UpdateTask.nextUpdateDelay = Math.max(UpdateTask.nextUpdateDelay, (int) Math.ceil(dynmapConfiguration.updaterate));
    }

    /**
     * Ask the server for a list of all player positions
     *
     * @return Player positions
     */
    @Override
    public HashMap<String, PlayerPosition> getPlayerPositions() throws IOException {
        // Make request for all players
        DynmapPlayerUpdate update = HTTP.makeJSONHTTPRequest(queryURL, DynmapPlayerUpdate.class);

        if (update == null) {
            AbstractModInitializer.LOGGER.error("queryURL {} for getPlayerPositions returned null", queryURL);
            return new HashMap<>();
        }

        // Build a list of positions
        PlayerPosition[] positions = new PlayerPosition[update.players.length];
        for (int i = 0; i < update.players.length; i++){
            DynmapPlayerUpdate.Player player = update.players[i];
            PlayerPosition playerPosition = new PlayerPosition(player.account, (int) Math.round(player.x), (int) Math.round(player.y), (int) Math.round(player.z), player.world);
            positions[i] = playerPosition;
            ClientMapHandler.registerPlayerPosition(playerPosition, markerStringTemplate.replace("_markers_/marker_{world}.json", "faces/32x32/" + player.account + ".png"));
        }

        return HandlePlayerPositions(positions);
    }

    @Override
    public HashSet<String> getMarkerLayers() {
        HashSet<String> layers = new HashSet<>();
        for (String world : worldNames) {
            DynmapMarkerUpdate u;
            var url = formatWorldUrl(markerStringTemplate, world);
            var uri = URI.create(url);
            try {
                u = HTTP.makeJSONHTTPRequest(uri.toURL(), DynmapMarkerUpdate.class);
            } catch (IOException e) {
                AbstractModInitializer.LOGGER.error("[getMarkerLayers] {} threw an IOException {}", url, e.getMessage());
                continue;
            }

            if (u == null) {
                AbstractModInitializer.LOGGER.error("[getMarkerLayers] {} returned null", url);
                continue;
            }

            layers.addAll(u.sets.keySet());
        }
        return layers;
    }


    @Override
    public void getWaypointPositions(boolean forceRefresh) throws IOException {
        if (serverEntry.needsMarkerLayerUpdate() && !partOfLiveAtlas) {
            serverEntry.setMarkerLayers(new ArrayList<>(getMarkerLayers()));
        }

        if (ClientMapHandler.getInstance() == null) return;

        String dimension;
        if (config.general.debugMode){
            dimension = firstWorldName;
        }
        else {
            dimension = currentDimension;
        }
        if (AbstractModInitializer.overwriteCurrentDimension && !Objects.equals(currentDimension, "")){
            dimension = currentDimension;
        }

        int newMarkerHash = serverEntry.getMarkerVisibilityHash();
        int newAreaMarkerHash = serverEntry.getAreaMarkerVisibilityHash();
        if (markerStringTemplate.isEmpty() || dimension.isEmpty() || !isKnownWorld(dimension)) {
            positions.clear();
            areaMarkers.clear();

            lastMarkerDimension = dimension;
            lastMarkerHash = newMarkerHash;
            lastAreaMarkerHash = newAreaMarkerHash;
            return;
        }

        if (lastMarkerDimension.equals(dimension)
                && newMarkerHash == lastMarkerHash
                && newAreaMarkerHash == lastAreaMarkerHash
                && !forceRefresh
        ) {
            ClientMapHandler.getInstance().handleMarkerWaypoints(positions);
            return;
        }

        var url = formatWorldUrl(markerStringTemplate, dimension);
        var uri = URI.create(url);
        positions.clear();
        areaMarkers.clear();

        try {
            DynmapMarkerUpdate update = HTTP.makeJSONHTTPRequest(uri.toURL(), DynmapMarkerUpdate.class);
            if (update == null) {
                AbstractModInitializer.LOGGER.error("[getWaypointPositions] {} returned null", url);
            } else {
                parseDynmapMarkerUpdate(update, dimension);
            }
        } catch (IOException | RuntimeException e) {
            positions.clear();
            areaMarkers.clear();

            throw e;
        }
        lastMarkerDimension = dimension;
        lastMarkerHash = newMarkerHash;
        lastAreaMarkerHash = newAreaMarkerHash;

        ClientMapHandler.getInstance().handleMarkerWaypoints(positions);
        ClientMapHandler.getInstance().handleAreaMarkers(areaMarkers);
    }

    private boolean isKnownWorld(String dimension) {
        if (worldNames.isEmpty()) return false;
        String escapedDimension = HTTP.escapeString(dimension);
        for (World world : worlds) {
            if (Objects.equals(world.name, dimension) || Objects.equals(world.name, escapedDimension)) return true;
        }
        return worldNames.contains(dimension) || worldNames.contains(escapedDimension);
    }

    @Override
    protected boolean isValidDimensionMapping(String clientDimension, String webDimension) {
        if (!isKnownWorld(webDimension)) return false;
        if (clientDimension.isEmpty()) return false;
        if (clientDimension.equals("minecraft:overworld")
                || clientDimension.equals("minecraft:the_nether")
                || clientDimension.equals("minecraft:the_end")) {
            return true;
        }
        String path = clientDimension.contains(":") ? clientDimension.substring(clientDimension.indexOf(':') + 1) : clientDimension;
        // Custom/modded client dimensions are only tracked when Dynmap exposes a world
        // matching the dimension id (or its namespace-stripped path). Otherwise Dynmap's
        // player JSON can fall back to the default "world" and would keep overworld markers.
        return Objects.equals(path, webDimension) || Objects.equals(clientDimension, webDimension);
    }

    private void parseDynmapMarkerUpdate(DynmapMarkerUpdate update, String dimension) {
        for (Map.Entry<String, DynmapMarkerUpdate.Set> set : update.sets.entrySet()){
            AbstractModInitializer.LOGGER.debug("[parseDynmapMarkerUpdate] {}: {}", set.getKey(), set.getValue());
            if (serverEntry.includeMarkerLayer(set.getKey())) {
                for (Map.Entry<String, DynmapMarkerUpdate.Set.Marker> markerEntry : set.getValue().markers.entrySet()) {
                    DynmapMarkerUpdate.Set.Marker m = markerEntry.getValue();
                    if (!serverEntry.includeMarker(m.label)) continue;
                    Position position = new Position(m.label, m.x, m.y, m.z, dimension + set.getKey() + markerEntry.getKey(), new MarkerLayer(set.getKey(), set.getValue().label));
                    positions.add(position);
                    ClientMapHandler.registerPosition(position,
                            (!config.general.showDefaultMarkerIcons && m.icon.equals("default")) ? null : markerStringTemplate.replace("marker_{world}.json", m.icon + ".png"));
                }
            }
            if (serverEntry.includeAreaMarkerLayer(set.getKey())) {
                for (Map.Entry<String, DynmapMarkerUpdate.Set.Area> areaEntry : set.getValue().areas.entrySet()) {
                    DynmapMarkerUpdate.Set.Area a = areaEntry.getValue();
                    if (!serverEntry.includeAreaMarker(a.label) || a.x.length < 2 || a.z.length < 2 || a.x.length != a.z.length) continue;
                    Double3[] points;
                    if (a.x.length > 2) {
                        points = new Double3[a.x.length];
                        for (int i = 0; i < a.x.length; i++) {
                            points[i] = new Double3(a.x[i], 0, a.z[i]);
                        }
                    } else {
                        points = new Double3[]{
                                new Double3(a.x[0], 0, a.z[0]),
                                new Double3(a.x[0], 0, a.z[1]),
                                new Double3(a.x[1], 0, a.z[1]),
                                new Double3(a.x[1], 0, a.z[0]),
                        };
                    }
                    areaMarkers.add(new AreaMarker(a.label, 0f, 0f, 0f, points,
                            new Color(a.color, a.opacity), new Color(a.fillcolor, a.fillopacity), dimension + set.getKey() + areaEntry.getKey(), new MarkerLayer(set.getKey(), set.getValue().label)));
                }
                for (Map.Entry<String, DynmapMarkerUpdate.Set.Circle> circleEntry : set.getValue().circles.entrySet()) {
                    DynmapMarkerUpdate.Set.Circle c = circleEntry.getValue();
                    if (!serverEntry.includeAreaMarker(c.label)) continue;
                    AbstractModInitializer.LOGGER.debug("[parseDynmapMarkerUpdate] adding new AreaMarker {}: {}", c.label, c);
                    areaMarkers.add(new AreaMarker(c.label, c.x, c.y, c.z, convertEllipseToPolygon(c),
                            new Color(c.color, c.opacity), new Color(c.fillcolor, c.fillopacity), dimension + set.getKey() + circleEntry.getKey(), new MarkerLayer(set.getKey(), set.getValue().label)));
                }
            }
        }
    }

    Double3[] convertEllipseToPolygon(DynmapMarkerUpdate.Set.Circle circle) {
        int N = 40;
        Double3[] points = new Double3[N];
        for (int i = 0; i < N; i++) {
            double a = (Math.PI * 2 / N) * i;
            points[i] = new Double3(circle.x + circle.xr * Math.sin(a), circle.y, circle.z + circle.zr * Math.cos(a));
        }
        return points;
    }

    @Override
    public List<String[]> getPossibleTileMaps() {
        return new ArrayList<>();
    }

    @Override
    public boolean downloadTiles(String map, AreaSelection areaSelection) {
        String template = null;
        for (World world : worlds) {
            if (world.name.equals(currentDimension)) {
                //TODO
                break;
            }
        }
        if (template == null) return false;
        //TODO
        return false;
    }
}