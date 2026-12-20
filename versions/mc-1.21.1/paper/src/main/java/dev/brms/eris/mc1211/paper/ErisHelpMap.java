// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bukkit.help.HelpMap;
import org.bukkit.help.HelpTopic;
import org.bukkit.help.HelpTopicFactory;

/**
 * The server's help map. Eris has no {@code /help} index of plugin commands (the vanilla command
 * tree is the only help a player sees, and {@code /help} is not a Bukkit command here), so the map
 * is a registry that accepts what plugins add and hands it back: topics by name, the topic
 * factories plugins register for their own command classes, and the ignored-plugin list. A plugin
 * that registers a topic factory at load time, as WorldEdit does, therefore works; nothing renders
 * the topics to a player.
 */
final class ErisHelpMap implements HelpMap {

    private final Map<String, HelpTopic> topics = new ConcurrentHashMap<>();
    private final Map<Class<?>, HelpTopicFactory<?>> factories = new ConcurrentHashMap<>();
    private final List<String> ignoredPlugins = new CopyOnWriteArrayList<>();

    @Override
    public HelpTopic getHelpTopic(String topicName) {
        if (topicName == null) {
            return null;
        }
        return topics.get(topicName);
    }

    @Override
    public Collection<HelpTopic> getHelpTopics() {
        return new ArrayList<>(topics.values());
    }

    @Override
    public void addTopic(HelpTopic topic) {
        topics.putIfAbsent(topic.getName(), topic);
    }

    @Override
    public void clear() {
        topics.clear();
    }

    @Override
    public void registerHelpTopicFactory(Class<?> commandClass, HelpTopicFactory<?> factory) {
        if (commandClass == null || factory == null) {
            throw new IllegalArgumentException("commandClass and factory must not be null");
        }
        factories.put(commandClass, factory);
    }

    @Override
    public List<String> getIgnoredPlugins() {
        return ignoredPlugins;
    }
}
