#pragma once

#include <rime_api.h>

#include <atomic>
#include <list>
#include <map>
#include <memory>
#include <stdexcept>
#include <string>

class SessionHolder {
 public:
  SessionHolder() {
    auto* api = rime_get_api();
    id_ = api->create_session();

    if (!id_) {
      throw std::runtime_error("Failed to create session");
    }
  }

  SessionHolder(SessionHolder&&) = delete;

  ~SessionHolder() {
    if (id_) {
      rime_get_api()->destroy_session(id_);
    }
  }

  RimeSessionId id() const { return id_; }

 private:
  RimeSessionId id_ = 0;
};

/**
 * Keeps one librime session per client app, so each app keeps its own schema
 * and runtime options. An empty app name is the session shared by every app.
 *
 * The sessions are the only owner of that state: a new one starts from the
 * defaults librime restores out of user.yaml, and a dropped one simply goes
 * back to them. All methods must be called on the rime thread.
 */
class SessionPool {
 public:
  /** Maximum live sessions; the least recently used one is evicted. */
  static constexpr size_t kCapacity = 8;

  enum ActivateResult {
    kActivateFailed = -1,
    kActivateUnchanged = 0,
    kActivateReused = 1,
    kActivateCreated = 2,
  };

  /**
   * Makes the session of `app` the active one, creating it when needed. An
   * empty `app` selects the session shared by every app.
   *
   * Clears the composition of the previous session so a half typed word does
   * not leak into the next app.
   */
  ActivateResult activate(const std::string& app) {
    if (app == activeApp_ && active_) return kActivateUnchanged;

    auto it = sessions_.find(app);
    if (it != sessions_.end()) {
      auto next = it->second;
      switchActive(next, app);
      return kActivateReused;
    }

    std::shared_ptr<SessionHolder> holder;
    // create_session emits notifications for the new session while the old
    // one is still active; let them through instead of dropping them.
    allowForeignNotifications_.store(true);
    try {
      holder = std::make_shared<SessionHolder>();
    } catch (...) {
      allowForeignNotifications_.store(false);
      return kActivateFailed;
    }
    allowForeignNotifications_.store(false);

    if (sessions_.size() >= kCapacity) {
      evictLeastRecentlyUsed();
    }
    sessions_[app] = holder;
    switchActive(holder, app);
    return kActivateCreated;
  }

  void releaseAll() {
    sessions_.clear();
    lru_.clear();
    active_.reset();
    activeApp_.clear();
    activeId_.store(0);
  }

  RimeSessionId activeId() const { return activeId_.load(); }

  bool hasActive() const { return active_ != nullptr; }

  size_t size() const { return sessions_.size(); }

  bool allowForeignNotifications() const {
    return allowForeignNotifications_.load();
  }

 private:
  std::map<std::string, std::shared_ptr<SessionHolder>> sessions_;
  std::list<std::string> lru_;
  std::shared_ptr<SessionHolder> active_;
  std::string activeApp_;
  std::atomic<RimeSessionId> activeId_{0};
  std::atomic<bool> allowForeignNotifications_{false};

  void touch(const std::string& app) {
    lru_.remove(app);
    lru_.push_back(app);
  }

  void switchActive(const std::shared_ptr<SessionHolder>& next,
                    const std::string& app) {
    if (active_ && active_ != next) {
      // drop the previous app's unfinished composition
      rime_get_api()->clear_composition(activeId_.load());
    }
    active_ = next;
    activeApp_ = app;
    activeId_.store(next ? next->id() : 0);
    touch(app);
  }

  void evictLeastRecentlyUsed() {
    for (auto i = lru_.begin(); i != lru_.end(); ++i) {
      if (*i == activeApp_) continue;
      sessions_.erase(*i);
      lru_.erase(i);
      return;
    }
  }
};
