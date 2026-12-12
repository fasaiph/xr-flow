
      import * as THREE from 'three';
      import * as xb from 'xrblocks';

      const mat = (c, e = 0.15) => new THREE.MeshStandardMaterial({color: c, emissive: c, emissiveIntensity: e, roughness: 0.6});

      // Text label on a transparent canvas
      function makeLabel() {
        const canvas = document.createElement('canvas');
        canvas.width = 1024; canvas.height = 192;
        const tex = new THREE.CanvasTexture(canvas);
        const sprite = new THREE.Sprite(new THREE.SpriteMaterial({map: tex, transparent: true, depthTest: false}));
        sprite.scale.set(0.8, 0.15, 1);
        sprite.renderOrder = 10;
        sprite.xb = {pointerEvents: 'none'};
        sprite.setText = (text) => {
          const ctx = canvas.getContext('2d');
          ctx.clearRect(0, 0, canvas.width, canvas.height);
          ctx.font = 'bold 64px sans-serif';
          ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
          ctx.fillStyle = '#ffffff';
          ctx.fillText(text, canvas.width / 2, canvas.height / 2);
          tex.needsUpdate = true;
        };
        return sprite;
      }

      // Heart texture for particles
      function makeHeartTexture() {
        const c = document.createElement('canvas');
        c.width = c.height = 128;
        const ctx = c.getContext('2d');
        ctx.fillStyle = '#ff4fa3';
        ctx.beginPath();
        ctx.moveTo(64, 110);
        ctx.bezierCurveTo(10, 70, 10, 20, 40, 20);
        ctx.bezierCurveTo(55, 20, 64, 32, 64, 42);
        ctx.bezierCurveTo(64, 32, 73, 20, 88, 20);
        ctx.bezierCurveTo(118, 20, 118, 70, 64, 110);
        ctx.fill();
        return new THREE.CanvasTexture(c);
      }

      function buildDog() {
        const dog = new THREE.Group();
        const fur = mat(0xffa53a), white = mat(0xfff4e0), pink = mat(0xff6fa8, 0.4);
        const body = new THREE.Mesh(new THREE.CapsuleGeometry(0.12, 0.28, 6, 12), fur);
        body.rotation.x = Math.PI / 2; body.position.y = 0.32;
        dog.add(body);
        const belly = new THREE.Mesh(new THREE.SphereGeometry(0.1, 12, 10), white);
        belly.scale.set(1, 0.7, 1.6); belly.position.set(0, 0.25, 0.02);
        dog.add(belly);
        // Legs on hip pivots so they can swing
        dog.userData.legs = [];
        for (const [x, z] of [[0.08, 0.15], [-0.08, 0.15], [0.08, -0.15], [-0.08, -0.15]]) {
          const hip = new THREE.Group();
          hip.position.set(x, 0.26, z);
          const leg = new THREE.Mesh(new THREE.CylinderGeometry(0.035, 0.03, 0.26, 10), fur);
          leg.position.y = -0.13;
          const paw = new THREE.Mesh(new THREE.SphereGeometry(0.04, 10, 8), white);
          paw.position.set(0, -0.25, 0.01);
          hip.add(leg, paw);
          dog.add(hip);
          dog.userData.legs.push(hip);
        }
        // Head on a neck pivot
        const head = new THREE.Group();
        head.position.set(0, 0.4, 0.2);
        const skull = new THREE.Mesh(new THREE.SphereGeometry(0.11, 16, 12), fur);
        skull.position.set(0, 0.08, 0.05);
        const snout = new THREE.Mesh(new THREE.BoxGeometry(0.1, 0.08, 0.1), white);
        snout.position.set(0, 0.04, 0.15);
        const nose = new THREE.Mesh(new THREE.SphereGeometry(0.025, 10, 8), mat(0x6040ff, 0.5));
        nose.position.set(0, 0.08, 0.2);
        const tongue = new THREE.Mesh(new THREE.BoxGeometry(0.04, 0.01, 0.06), pink);
        tongue.position.set(0, 0.0, 0.2); tongue.rotation.x = 0.4;
        head.add(skull, snout, nose, tongue);
        for (const s of [1, -1]) {
          const eye = new THREE.Mesh(new THREE.SphereGeometry(0.022, 10, 8), mat(0xffffff, 0.3));
          eye.position.set(0.045 * s, 0.12, 0.14);
          const pupil = new THREE.Mesh(new THREE.SphereGeometry(0.012, 8, 6), mat(0x3399ff, 0.6));
          pupil.position.set(0.045 * s, 0.12, 0.16);
          const ear = new THREE.Mesh(new THREE.ConeGeometry(0.045, 0.12, 10), mat(0xd9702a));
          ear.position.set(0.085 * s, 0.13, 0.02); ear.rotation.z = -2.6 * s; ear.scale.z = 0.4;
          head.add(eye, pupil, ear);
        }
        dog.add(head);
        const collar = new THREE.Mesh(new THREE.TorusGeometry(0.08, 0.018, 8, 20), mat(0x33ddff, 0.4));
        collar.position.set(0, 0.4, 0.17); collar.rotation.x = Math.PI / 2 - 0.4;
        dog.add(collar);
        // Tail
        const tail = new THREE.Group();
        tail.position.set(0, 0.38, -0.25);
        const tailMesh = new THREE.Mesh(new THREE.CylinderGeometry(0.015, 0.03, 0.18, 8), fur);
        tailMesh.position.y = 0.09;
        tail.add(tailMesh); tail.rotation.x = -0.6;
        dog.add(tail);
        Object.assign(dog.userData, {head, tail, body, tongue});
        return dog;
      }

      function buildBowl() {
        const bowl = new THREE.Group();
        const base = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.08, 0.06, 20, 1, true), mat(0x33ccff, 0.35));
        base.position.y = 0.03;
        base.material.side = THREE.DoubleSide;
        const rim = new THREE.Mesh(new THREE.TorusGeometry(0.11, 0.012, 8, 24), mat(0x66eeff, 0.4));
        rim.rotation.x = Math.PI / 2; rim.position.y = 0.06;
        const bottom = new THREE.Mesh(new THREE.CircleGeometry(0.08, 20), mat(0x33ccff, 0.35));
        bottom.rotation.x = -Math.PI / 2; bottom.position.y = 0.005;
        bowl.add(base, rim, bottom);
        bowl.userData.kibble = [];
        for (let i = 0; i < 12; i++) {
          const k = new THREE.Mesh(new THREE.SphereGeometry(0.02, 8, 6), mat(i % 2 ? 0xffcc33 : 0xff8844, 0.3));
          const a = Math.random() * Math.PI * 2, r = Math.random() * 0.07;
          k.position.set(Math.cos(a) * r, 0.03 + Math.random() * 0.03, Math.sin(a) * r);
          bowl.add(k);
          bowl.userData.kibble.push(k);
        }
        return bowl;
      }

      class MainScript extends xb.Script {
        static dependencies = {depth: xb.Depth, user: xb.User};

        init({depth, user}) {
          this.depth = depth; this.user = user;
          this.add(new THREE.HemisphereLight(0xffffff, 0x666666, 3));
          const dir = new THREE.DirectionalLight(0xffffff, 1.5);
          dir.position.set(1, 3, 1);
          this.add(dir);

          this.dog = buildDog(); this.dog.visible = false; this.add(this.dog);
          this.bowl = buildBowl(); this.bowl.visible = false; this.add(this.bowl);
          this.label = makeLabel();
          this.label.setText('Pinch the floor to place your dog');
          this.label.position.set(0, xb.user.height - 0.2, -1.2);
          this.add(this.label);

          this.heartTex = makeHeartTexture();
          this.hearts = [];
          this.state = 'none'; // none, idle, walking, eating, happy
          this.clock = new THREE.Clock();
          this.jumpT = 0; this.popT = 0; this.eatTimer = 0; this.happyT = 0;
          this.tmp = new THREE.Vector3(); this.fwd = new THREE.Vector3();
        }

        isDogPart(obj) {
          while (obj) { if (obj === this.dog) return true; obj = obj.parent; }
          return false;
        }

        spawnHearts(pos, n = 6) {
          for (let i = 0; i < n; i++) {
            const s = new THREE.Sprite(new THREE.SpriteMaterial({map: this.heartTex, transparent: true, depthWrite: false}));
            s.xb = {pointerEvents: 'none'};
            s.position.copy(pos).add(new THREE.Vector3((Math.random() - 0.5) * 0.2, 0, (Math.random() - 0.5) * 0.2));
            s.scale.setScalar(0.06);
            s.userData = {life: 0, vx: (Math.random() - 0.5) * 0.2, vz: (Math.random() - 0.5) * 0.2};
            this.add(s);
            this.hearts.push(s);
          }
        }

        onSelectStart(event) {
          const hit = event.intersection;
          // Pet the dog
          if (this.dog.visible && hit && this.isDogPart(hit.object)) {
            this.jumpT = 0.6;
            this.happyT = 1.5;
            this.spawnHearts(this.tmp.copy(this.dog.position).setY(this.dog.position.y + 0.6), 8);
            this.label.setText('Good dog!');
            return;
          }
          if (event.surface !== this.depth.depthMesh || !hit || !hit.point) return;
          const p = hit.point;
          if (!this.dog.visible) {
            // Place the dog facing me
            this.dog.position.copy(p);
            const cam = xb.core.camera.getWorldPosition(this.tmp);
            this.dog.rotation.y = Math.atan2(cam.x - p.x, cam.z - p.z);
            this.dog.visible = true;
            this.dog.scale.setScalar(0.01);
            this.popDog = 0;
            this.state = 'idle';
            this.spawnHearts(this.tmp.copy(p).setY(p.y + 0.5), 5);
            this.label.setText('Pinch the floor to put down food');
            return;
          }
          // Place or refill the bowl
          this.bowl.position.copy(p);
          this.bowl.visible = true;
          this.bowl.userData.kibble.forEach(k => { k.visible = true; });
          this.popT = 0.4;
          this.state = 'walking';
          this.label.setText('Here comes your dog!');
        }

        update() {
          try { this.tick(); } catch (e) { /* stay alive */ }
        }

        tick() {
          const dt = Math.min(this.clock.getDelta(), 0.05);
          const t = this.clock.elapsedTime;
          const d = this.dog, u = d.userData;

          // Label: follow head before placing, then hover over the dog
          if (!d.visible) {
            const cam = xb.core.camera;
            cam.getWorldPosition(this.tmp); cam.getWorldDirection(this.fwd);
            this.fwd.y = 0; if (this.fwd.lengthSq() < 1e-4) this.fwd.set(0, 0, -1);
            this.fwd.normalize();
            const target = this.tmp.clone().addScaledVector(this.fwd, 1.2); target.y -= 0.15;
            this.label.position.lerp(target, 0.1);
          } else {
            this.label.position.set(d.position.x, d.position.y + 0.8 + Math.sin(t * 2) * 0.01, d.position.z);
          }

          // Hearts float up and fade
          for (let i = this.hearts.length - 1; i >= 0; i--) {
            const h = this.hearts[i];
            h.userData.life += dt;
            h.position.y += dt * 0.3;
            h.position.x += h.userData.vx * dt;
            h.position.z += h.userData.vz * dt;
            h.material.opacity = Math.max(0, 1 - h.userData.life / 1.5);
            if (h.userData.life > 1.5) { this.remove(h); h.material.dispose(); this.hearts.splice(i, 1); }
          }

          // Bowl pop
          if (this.popT > 0) {
            this.popT -= dt;
            const k = 1 + Math.sin(Math.max(0, this.popT) / 0.4 * Math.PI) * 0.3;
            this.bowl.scale.setScalar(k);
          }

          if (!d.visible) return;
          // Dog appear pop
          if (this.popDog !== undefined && this.popDog < 1) {
            this.popDog = Math.min(1, this.popDog + dt * 3);
            d.scale.setScalar(this.popDog < 1 ? 0.01 + Math.sin(this.popDog * Math.PI / 2) * 1.1 : 1);
          }

          let walking = false, tailSpeed = 6, headPitch = Math.sin(t * 1.3) * 0.08;
          if (this.state === 'walking' && this.bowl.visible) {
            const dx = this.bowl.position.x - d.position.x, dz = this.bowl.position.z - d.position.z;
            const dist = Math.hypot(dx, dz);
            const goalYaw = Math.atan2(dx, dz);
            let dy = goalYaw - d.rotation.y;
            dy = Math.atan2(Math.sin(dy), Math.cos(dy));
            d.rotation.y += dy * Math.min(1, dt * 6);
            if (dist > 0.32) {
              const step = Math.min(dist - 0.32, 0.55 * dt);
              d.position.x += dx / dist * step;
              d.position.z += dz / dist * step;
              d.position.y += (this.bowl.position.y - d.position.y) * Math.min(1, dt * 3);
              walking = true; tailSpeed = 14;
            } else {
              this.state = 'eating'; this.eatTimer = 0;
              this.label.setText('Nom nom nom...');
            }
          } else if (this.state === 'eating') {
            headPitch = 0.7 + Math.sin(t * 12) * 0.15;
            tailSpeed = 16;
            this.eatTimer += dt;
            if (this.eatTimer > 0.5) {
              this.eatTimer = 0;
              const k = this.bowl.userData.kibble.find(k => k.visible);
              if (k) {
                k.visible = false;
              } else {
                this.state = 'happy'; this.happyT = 2; this.jumpT = 0.6;
                this.spawnHearts(this.tmp.copy(d.position).setY(d.position.y + 0.6), 10);
                this.label.setText('Yum! Pinch floor to refill');
              }
            }
          } else if (this.state === 'happy' && this.happyT <= 0) {
            this.state = 'idle';
          }

          if (this.happyT > 0) { this.happyT -= dt; tailSpeed = 22; }
          // Jump
          let jumpY = 0;
          if (this.jumpT > 0) {
            this.jumpT -= dt;
            jumpY = Math.sin(Math.max(0, this.jumpT) / 0.6 * Math.PI) * 0.15;
          }

          // Idle motion: breathing, tail, legs, head
          u.body.scale.set(1, 1, 1 + Math.sin(t * 3) * 0.03);
          u.body.position.y = 0.32 + jumpY + (walking ? Math.abs(Math.sin(t * 12)) * 0.015 : 0);
          u.head.position.y = 0.4 + jumpY;
          u.tail.position.y = 0.38 + jumpY;
          u.tail.rotation.z = Math.sin(t * tailSpeed) * 0.6;
          u.head.rotation.x = THREE.MathUtils.lerp(u.head.rotation.x, headPitch, Math.min(1, dt * 8));
          u.tongue.visible = this.happyT > 0 || this.state === 'eating' || walking;
          u.legs.forEach((leg, i) => {
            const phase = (i === 0 || i === 3) ? 0 : Math.PI;
            leg.rotation.x = walking ? Math.sin(t * 12 + phase) * 0.5 : leg.rotation.x * 0.8;
            leg.position.y = 0.26 + jumpY;
          });
        }

        dispose() {
          this.hearts.forEach(h => { this.remove(h); h.material.dispose(); });
          this.hearts = [];
          if (this.heartTex) this.heartTex.dispose();
        }
      }

      document.addEventListener('DOMContentLoaded', () => {
        const options = new xb.Options();
        options.enableDepth();
        options.reticles.projectOnDepthMesh = true;
        options.enableReticles();
        xb.add(new MainScript());
        xb.init(options);
      });
    