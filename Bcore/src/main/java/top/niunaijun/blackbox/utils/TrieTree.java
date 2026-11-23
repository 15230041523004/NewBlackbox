package top.niunaijun.blackbox.utils;

import java.util.List;

public class TrieTree {

    private final TrieNode root = new TrieNode();

    private static class TrieNode {
        char content;
        String word;
        volatile boolean isEnd = false;
        private static final TrieNode[] EMPTY_CHILDREN = new TrieNode[0];
        private volatile TrieNode[] children = EMPTY_CHILDREN;

        public TrieNode() {}

        public TrieNode(char content, String word) {
            this.content = content;
            this.word = word;
        }

        public TrieNode nextNode(char content) {
            TrieNode[] nodes = children;
            for (int i = 0; i < nodes.length; i++) {
                if (nodes[i].content == content)
                    return nodes[i];
            }
            return null;
        }

        public synchronized TrieNode getOrCreateChild(char content, String word) {
            TrieNode[] nodes = children;
            for (int i = 0; i < nodes.length; i++) {
                if (nodes[i].content == content)
                    return nodes[i];
            }
            TrieNode newNode = new TrieNode(content, word);
            TrieNode[] newNodes = new TrieNode[nodes.length + 1];
            System.arraycopy(nodes, 0, newNodes, 0, nodes.length);
            newNodes[nodes.length] = newNode;
            children = newNodes;
            return newNode;
        }
    }

    public synchronized void add(String word) {
        if (word == null || word.isEmpty()) return;
        TrieNode current = root;
        StringBuilder wordBuilder = new StringBuilder();
        int len = word.length();
        for (int index = 0; index < len; ++index) {
            char content = word.charAt(index);
            wordBuilder.append(content);
            current = current.getOrCreateChild(content, wordBuilder.toString());
            if (index == (len - 1)) {
                current.isEnd = true;
            }
        }
    }

    public void addAll(List<String> words) {
        if (words == null) return;
        for (String word : words) {
            add(word);
        }
    }

    public String search(String word) {
        if (word == null) return null;
        TrieNode current = root;
        int len = word.length();
        for (int index = 0; index < len; ++index) {
            char content = word.charAt(index);
            current = current.nextNode(content);
            if (current == null) {
                return null;
            }
            if (current.isEnd) {
                return current.word;
            }
        }
        return null;
    }
}
